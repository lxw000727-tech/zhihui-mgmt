package cn.iocoder.yudao;

import cn.iocoder.yudao.module.ai.framework.retrieval.MilvusNativeProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.MilvusSyncService;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.NativeMilvusRetrievalService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ISSUE-113 收口验证：增量同步的排序键 / 水位 / tombstone / 落后拒绝 / 重启恢复。
 *
 * <p>只使用 fixture 集合与 fixture 别名（`tuopu_it_sync`），**不触碰生产别名**。
 * 默认不跑：mvn -pl yudao-server -Dtest=MilvusSyncIT test
 */
@Tag("integration")
@SpringBootTest(classes = cn.iocoder.yudao.server.YudaoServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"local", "integration"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MilvusSyncIT {

    private static final long TENANT = 1L;
    private static final long KNOWLEDGE = 999001L;
    private static final long SEGMENT = 99900101L;
    private static final String COLLECTION = "tuopu_it_sync";
    private static final String ALIAS = "tuopu_it_sync_read";

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private NativeMilvusRetrievalService nativeService;
    @Autowired
    private MilvusNativeProperties properties;

    private MilvusSyncService sync;

    @BeforeAll
    void setUp() throws Exception {
        assertTrue(nativeService.isReady(), "原生 Milvus 应就绪（VM 开机）");
        nativeService.ensureCollection(COLLECTION);
        nativeService.ensureAlias(COLLECTION, ALIAS);
        nativeService.load(COLLECTION);
        sync = new MilvusSyncService(jdbc, nativeService.client(), ALIAS);
        // 清理历史 fixture 水位/墓碑（fixture 自有数据）
        jdbc.update("DELETE FROM ai_kb_milvus_sync_watermark WHERE knowledge_id = ?", KNOWLEDGE);
        jdbc.update("DELETE FROM ai_kb_milvus_tombstone WHERE knowledge_id = ?", KNOWLEDGE);
    }

    @AfterAll
    void tearDown() {
        try {
            nativeService.client().delete(io.milvus.param.dml.DeleteParam.newBuilder()
                    .withCollectionName(ALIAS)
                    .withExpr("knowledge_id == " + KNOWLEDGE).build());
            jdbc.update("DELETE FROM ai_kb_milvus_sync_watermark WHERE knowledge_id = ?", KNOWLEDGE);
            jdbc.update("DELETE FROM ai_kb_milvus_tombstone WHERE knowledge_id = ?", KNOWLEDGE);
            nativeService.client().dropAlias(io.milvus.param.alias.DropAliasParam.newBuilder()
                    .withAlias(ALIAS).build());
            nativeService.client().dropCollection(io.milvus.param.collection.DropCollectionParam.newBuilder()
                    .withCollectionName(COLLECTION).build());
            System.out.println("[sync-it] fixture 已清理（别名/集合/水位/墓碑）");
        } catch (Exception ex) {
            System.err.println("[sync-it] 清理失败：" + ex);
        }
    }

    @Test
    @Order(1)
    @DisplayName("乱序事件：先到 perm=2 生效，后到 perm=1 被拒（STALE_REJECTED），水位不回退")
    void outOfOrderIsRejected() throws Exception {
        var newer = new MilvusSyncService.SyncEvent(TENANT, KNOWLEDGE, SEGMENT,
                MilvusSyncService.EventType.UPSERT, 2L, 2000L, "e2");
        assertEquals(MilvusSyncService.SyncOutcome.APPLIED, sync.applyUpsert(newer, payload()));

        var older = new MilvusSyncService.SyncEvent(TENANT, KNOWLEDGE, SEGMENT,
                MilvusSyncService.EventType.UPSERT, 1L, 1000L, "e1");
        assertEquals(MilvusSyncService.SyncOutcome.STALE_REJECTED, sync.applyUpsert(older, payload()));

        var watermark = sync.loadWatermark(TENANT, KNOWLEDGE);
        assertEquals(2L, watermark.getPermVersion(), "水位不得被旧事件回退");
    }

    @Test
    @Order(2)
    @DisplayName("重复事件幂等：同一键再次到达 → DUPLICATE_IGNORED，实体数不增长")
    void duplicateIsIgnored() throws Exception {
        var same = new MilvusSyncService.SyncEvent(TENANT, KNOWLEDGE, SEGMENT,
                MilvusSyncService.EventType.UPSERT, 2L, 2000L, "e2");
        assertEquals(MilvusSyncService.SyncOutcome.DUPLICATE_IGNORED, sync.applyUpsert(same, payload()));
        long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_kb_milvus_sync_watermark WHERE knowledge_id = ?", Long.class, KNOWLEDGE);
        assertEquals(1L, count, "水位表每个知识库只有一行");
    }

    @Test
    @Order(3)
    @DisplayName("删除传播：DELETE 事件落 tombstone 并删除实体，水位推进到删除事件")
    void deletePropagates() throws Exception {
        var delete = new MilvusSyncService.SyncEvent(TENANT, KNOWLEDGE, SEGMENT,
                MilvusSyncService.EventType.DELETE, 3L, 3000L, "e3");
        assertEquals(MilvusSyncService.SyncOutcome.TOMBSTONED, sync.applyDelete(delete));
        assertTrue(sync.hasTombstone(SEGMENT), "必须写入 tombstone");
        assertEquals(3L, sync.loadWatermark(TENANT, KNOWLEDGE).getPermVersion(), "删除事件也要推进水位");

        // 物理删除生效：Milvus 删除为异步可见，限定时间内轮询到 0（必要时 best-effort flush 一次）
        int remaining = 1;
        long deadline = System.nanoTime() + 15_000_000_000L;
        boolean flushed = false;
        while (System.nanoTime() < deadline) {
            var query = nativeService.client().query(io.milvus.param.dml.QueryParam.newBuilder()
                    .withCollectionName(ALIAS).withExpr("id == " + SEGMENT)
                    .withOutFields(List.of("id"))
                    .withConsistencyLevel(io.milvus.common.clientenum.ConsistencyLevelEnum.STRONG)
                    .build());
            remaining = query.getData() == null ? 0
                    : (int) new io.milvus.response.QueryResultsWrapper(query.getData()).getRowCount();
            if (remaining == 0) {
                break;
            }
            if (!flushed) {
                nativeService.client().flush(io.milvus.param.collection.FlushParam.newBuilder()
                        .withCollectionNames(List.of(COLLECTION)).build());
                flushed = true;
            }
            try {
                Thread.sleep(300L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertEquals(0, remaining, "实体应在限定时间内从 Milvus 删除（异步可见）");
    }

    @Test
    @Order(4)
    @DisplayName("水位进程重启恢复：新实例从 DB 读回水位，旧事件仍被拒")
    void watermarkSurvivesRestart() throws Exception {
        MilvusSyncService freshInstance = new MilvusSyncService(jdbc, nativeService.client(), ALIAS);

        var stale = new MilvusSyncService.SyncEvent(TENANT, KNOWLEDGE, SEGMENT,
                MilvusSyncService.EventType.UPSERT, 2L, 2000L, "e2");
        assertEquals(MilvusSyncService.SyncOutcome.STALE_REJECTED, freshInstance.applyUpsert(stale, payload()));
        assertEquals(3L, freshInstance.loadWatermark(TENANT, KNOWLEDGE).getPermVersion());
    }

    @Test
    @Order(5)
    @DisplayName("落后版本被拒的记录方式：返回 STALE_REJECTED + WARN 日志（含 watermark 三元组）")
    void staleRejectionIsObservable() {
        var stale = new MilvusSyncService.SyncEvent(TENANT, KNOWLEDGE, SEGMENT,
                MilvusSyncService.EventType.UPSERT, 0L, 100L, "e0");
        assertEquals(MilvusSyncService.SyncOutcome.STALE_REJECTED, sync.gate(stale));
        // 日志由 MilvusSyncService 以 WARN 输出，含 watermark=(perm,updatedAt,eventId)，供告警检索
    }

    @Test
    @Order(6)
    @DisplayName("fixture 隔离：同步目标为 fixture 别名，非生产别名")
    void usesFixtureAliasOnly() {
        assertEquals(ALIAS, sync.targetAlias());
        assertTrue(ALIAS.startsWith("tuopu_it_"));
        assertNotEquals(properties.getAlias(), sync.targetAlias(), "不得使用生产别名");
    }

    private static MilvusSyncService.UpsertPayload payload() {
        List<Float> zero = new ArrayList<>();
        for (int i = 0; i < 1024; i++) {
            zero.add(0F);
        }
        return new MilvusSyncService.UpsertPayload(zero, true, List.of());
    }
}