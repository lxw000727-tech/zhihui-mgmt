package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.mq.core.MqEventEnvelope;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 索引同步消费逻辑（阶段二第 3 部分）：以 MySQL 为真相源、删除判定、旧事件跳过、失败上抛。
 */
class KbSegmentSyncHandlerTest {

    private static final long TENANT = 1L;
    private static final long KNOWLEDGE = 3L;
    private static final long SEGMENT = 990001L;

    private JdbcTemplate jdbc;
    private KbSegmentSyncHandler handler;
    private MilvusSyncService milvusSync;
    private ElasticsearchIndexService esIndex;
    private AiModelService modelService;

    @BeforeEach
    void setUp() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:kbh_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE ai_knowledge (id BIGINT PRIMARY KEY, dept_scope_mode VARCHAR(16),"
                + " perm_version BIGINT, embedding_model_id BIGINT, deleted BOOLEAN DEFAULT FALSE,"
                + " tenant_id BIGINT NOT NULL)");
        jdbc.execute("CREATE TABLE ai_knowledge_segment (id BIGINT PRIMARY KEY, knowledge_id BIGINT,"
                + " document_id BIGINT, content CLOB, status INT, update_time DATETIME,"
                + " deleted BOOLEAN DEFAULT FALSE, tenant_id BIGINT NOT NULL)");
        jdbc.execute("CREATE TABLE ai_knowledge_dept (knowledge_id BIGINT, dept_id BIGINT,"
                + " deleted BOOLEAN DEFAULT FALSE, tenant_id BIGINT NOT NULL)");
        jdbc.update("INSERT INTO ai_knowledge VALUES (?,?,?,?,FALSE,?)", KNOWLEDGE, "CUSTOM", 7L, 6L, TENANT);

        milvusSync = mock(MilvusSyncService.class);
        esIndex = mock(ElasticsearchIndexService.class);
        modelService = mock(AiModelService.class);
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        when(embeddingModel.embed(any(String.class))).thenReturn(new float[]{0.1f, 0.2f});
        when(modelService.getEmbeddingModel(anyLong())).thenReturn(embeddingModel);

        handler = new KbSegmentSyncHandler();
        ReflectionTestUtils.setField(handler, "jdbcTemplate", jdbc);
        ReflectionTestUtils.setField(handler, "milvusSyncService", milvusSync);
        ReflectionTestUtils.setField(handler, "elasticsearchIndexService", esIndex);
        ReflectionTestUtils.setField(handler, "modelService", modelService);
        ReflectionTestUtils.setField(handler, "serialGuard", SerialGuard.noop());
    }

    @Test
    @DisplayName("UPSERT：以库中内容与权限为真相源，写 Milvus + ES")
    void upsertUsesDbAsSourceOfTruth() throws Exception {
        insertSegment(0); // CommonStatusEnum.ENABLE = 0
        jdbc.update("INSERT INTO ai_knowledge_dept VALUES (?,?,FALSE,?)", KNOWLEDGE, 12L, TENANT);
        when(milvusSync.gate(any())).thenReturn(MilvusSyncService.SyncOutcome.APPLIED);
        when(milvusSync.applyUpsert(any(), any())).thenReturn(MilvusSyncService.SyncOutcome.APPLIED);

        handler.handle(envelope("UPSERT", SEGMENT));

        var eventCaptor = org.mockito.ArgumentCaptor.forClass(MilvusSyncService.SyncEvent.class);
        var payloadCaptor = org.mockito.ArgumentCaptor.forClass(MilvusSyncService.UpsertPayload.class);
        verify(milvusSync).applyUpsert(eventCaptor.capture(), payloadCaptor.capture());
        verify(esIndex).syncSegment(eq(TENANT), any());

        assertEquals(7L, eventCaptor.getValue().permVersion(), "权限版本取自 ai_knowledge 现值");
        assertEquals(2, payloadCaptor.getValue().vector().size());
        assertFalse(payloadCaptor.getValue().deptAll(), "CUSTOM 模式必须按部门过滤，不能放开");
        assertEquals(java.util.List.of(12L), payloadCaptor.getValue().deptIds());
    }

    @Test
    @DisplayName("DELETE：库中已无该行 → 双引擎删除")
    void deleteRemovesFromBothEngines() throws Exception {
        // 不插入 segment，模拟已被删除
        when(milvusSync.gate(any())).thenReturn(MilvusSyncService.SyncOutcome.APPLIED);
        when(milvusSync.applyDelete(any())).thenReturn(MilvusSyncService.SyncOutcome.TOMBSTONED);

        handler.handle(envelope("DELETE", SEGMENT));

        verify(milvusSync).applyDelete(any());
        verify(esIndex).deleteSegment(SEGMENT);
        verify(esIndex, never()).syncSegment(anyLong(), any());
    }

    @Test
    @DisplayName("停用视同删除：库中 status=0 时按删除处理")
    void disabledSegmentTreatedAsDelete() throws Exception {
        insertSegment(1); // CommonStatusEnum.DISABLE = 1
        when(milvusSync.gate(any())).thenReturn(MilvusSyncService.SyncOutcome.APPLIED);
        when(milvusSync.applyDelete(any())).thenReturn(MilvusSyncService.SyncOutcome.TOMBSTONED);

        handler.handle(envelope("UPSERT", SEGMENT));

        verify(milvusSync).applyDelete(any());
        verify(milvusSync, never()).applyUpsert(any(), any());
        verify(esIndex).deleteSegment(SEGMENT);
    }

    @Test
    @DisplayName("旧事件后到（STALE）：两个引擎都不写，绝不覆盖新数据")
    void staleEventTouchesNoEngine() throws Exception {
        insertSegment(0);
        when(milvusSync.gate(any())).thenReturn(MilvusSyncService.SyncOutcome.STALE_REJECTED);

        handler.handle(envelope("UPSERT", SEGMENT));

        verify(milvusSync, never()).applyUpsert(any(), any());
        verify(milvusSync, never()).applyDelete(any());
        verify(esIndex, never()).syncSegment(anyLong(), any());
        verify(esIndex, never()).deleteSegment(anyLong());
    }

    @Test
    @DisplayName("Milvus 写失败：异常向上抛出（交给 MQ 重试/死信），不静默吞掉")
    void milvusFailurePropagates() throws Exception {
        insertSegment(0);
        when(milvusSync.gate(any())).thenReturn(MilvusSyncService.SyncOutcome.APPLIED);
        when(milvusSync.applyUpsert(any(), any())).thenThrow(new IllegalStateException("milvus down"));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> handler.handle(envelope("UPSERT", SEGMENT)));
        assertTrue(ex.getMessage().contains("milvus down"));
        verify(esIndex, never()).syncSegment(anyLong(), any());
    }

    @Test
    @DisplayName("知识库不存在：跳过且不写任何引擎（宁可不索引，也不写错权限）")
    void missingKnowledgeSkips() throws Exception {
        insertSegment(0);
        jdbc.update("DELETE FROM ai_knowledge WHERE id = ?", KNOWLEDGE);

        handler.handle(envelope("UPSERT", SEGMENT));

        verify(milvusSync, never()).gate(any());
        verify(esIndex, never()).syncSegment(anyLong(), any());
    }

    // ========== helpers ==========

    private void insertSegment(int status) {
        jdbc.update("INSERT INTO ai_knowledge_segment VALUES (?,?,?,?,?,NOW(),FALSE,?)",
                SEGMENT, KNOWLEDGE, 55L, "客户原单登记规范：先建原始订单再转换。", status, TENANT);
    }

    private MqEventEnvelope envelope(String type, long segmentId) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("type", type);
        payload.put("tenantId", TENANT);
        payload.put("knowledgeId", KNOWLEDGE);
        payload.put("segmentId", segmentId);
        payload.put("segUpdatedAt", System.currentTimeMillis());
        MqEventEnvelope envelope = new MqEventEnvelope();
        envelope.setEventKey("kb-seg:" + segmentId + ":" + type + ":test");
        envelope.setBizType("kb.segment.sync");
        envelope.setBizId(String.valueOf(segmentId));
        envelope.setTenantId(TENANT);
        envelope.setTraceId("");
        envelope.setPayload(payload);
        return envelope;
    }

}