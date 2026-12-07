package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.mq.core.MqEventEnvelope;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeSegmentDO;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 知识库分段同步处理（阶段二第 3 部分）。
 *
 * <p>三条纪律：
 * <ol>
 *   <li><b>以 MySQL 为真相源</b>：事件只作触发信号，内容/状态/权限版本一律现查库，
 *       因此乱序与重复投递都不会把旧内容写回去；</li>
 *   <li><b>同库串行</b>：先取全局读锁（与全量重建互斥），再按 {@code (tenant, knowledge)} 取写锁；
 *       一致性哈希分片保证多实例下同键也只进一个消费者；</li>
 *   <li><b>水位条件推进</b>：旧事件被 gate 判为 STALE 直接跳过，水位不会回退。</li>
 * </ol>
 *
 * @author 智慧管理平台
 */
@Slf4j
@Component
public class KbSegmentSyncHandler {

    /** 消费组名（日志/排查用） */
    public static final String CONSUMER_GROUP = "ai.kb-segment-sync";

    @Resource
    private JdbcTemplate jdbcTemplate;
    @Resource
    private MilvusSyncService milvusSyncService;
    @Resource
    private ElasticsearchIndexService elasticsearchIndexService;
    @Resource
    private AiModelService modelService;
    @Resource
    private SerialGuard serialGuard;

    /**
     * 处理一条分段同步事件。
     *
     * <p>拿不到锁时抛异常，让容器重试（而不是静默丢弃）；
     * 重试耗尽后进死信队列，可从 {@code tuopu.ai.kb-sync.dlq} 人工补偿。
     */
    public void handle(MqEventEnvelope envelope) throws Exception {
        Map<String, Object> payload = envelope.getPayload();
        if (payload == null) {
            log.warn("[kb-sync][事件 {} 无 payload，跳过]", envelope.getEventKey());
            return;
        }
        Long tenantId = envelope.getTenantId();
        Long knowledgeId = asLong(payload.get("knowledgeId"));
        Long segmentId = asLong(payload.get("segmentId"));
        String type = asString(payload.get("type"));
        long segUpdatedAt = asLongOrZero(payload.get("segUpdatedAt"));
        if (tenantId == null || knowledgeId == null || segmentId == null || StrUtil.isBlank(type)) {
            log.warn("[kb-sync][事件 {} 关键字段缺失，跳过]", envelope.getEventKey());
            return;
        }

        // 串行域：全局读锁（与重建的写锁互斥）+ 该知识库的独占锁
        serialGuard.shared(tenantId + ":" + knowledgeId,
                () -> {
                    doHandle(tenantId, knowledgeId, segmentId, type, segUpdatedAt, envelope.getEventKey());
                    return null;
                });
    }

    private void doHandle(Long tenantId, Long knowledgeId, Long segmentId, String type,
                          long segUpdatedAt, String eventKey) throws Exception {
        // 1) 现查库：知识库元数据（权限版本 + 部门范围）
        Map<String, Object> knowledge = queryKnowledge(tenantId, knowledgeId);
        if (knowledge == null) {
            log.warn("[kb-sync][知识库不存在，跳过：tenant={} kb={} seg={}]", tenantId, knowledgeId, segmentId);
            return;
        }
        long permVersion = asLongOrZero(knowledge.get("perm_version"));
        // 2) 现查库：分段当前状态。
        //    注意 CommonStatusEnum.ENABLE = 0（不是 1），必须用 isEnable 判断，别写死数字
        AiKnowledgeSegmentDO segment = querySegment(tenantId, segmentId);
        boolean alive = segment != null
                && cn.iocoder.yudao.framework.common.enums.CommonStatusEnum.isEnable(segment.getStatus());
        boolean deleting = "DELETE".equals(type) || !alive;

        // 3) 排序键：一律用**事件时间**（毫秒），不用库里的 update_time。
        //    原因是 MySQL DATETIME 只有秒精度且会四舍五入：16:43:46.718 存成 16:43:47.000，
        //    而同一秒内的删除事件是 ...46.999，按库时间比较会被判成「旧事件」而拒绝（实测踩到）。
        //    事件时间是单调的，UPSERT/DELETE 同一基准，比较才有意义。
        long sortTime = segUpdatedAt > 0 ? segUpdatedAt
                : (segment != null && segment.getUpdateTime() != null
                ? segment.getUpdateTime().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                : System.currentTimeMillis());
        String sortEventId = eventKey == null ? "" : eventKey;
        MilvusSyncService.EventType eventType = deleting
                ? MilvusSyncService.EventType.DELETE : MilvusSyncService.EventType.UPSERT;
        MilvusSyncService.SyncEvent event = new MilvusSyncService.SyncEvent(
                tenantId, knowledgeId, segmentId, eventType, permVersion, sortTime, sortEventId);

        // 4) 幂等/防旧：gate 在写之前判重判旧
        MilvusSyncService.SyncOutcome gate = milvusSyncService.gate(event);
        if (gate != MilvusSyncService.SyncOutcome.APPLIED) {
            // DUPLICATE_IGNORED / STALE_REJECTED：旧事件后到，绝不覆盖新数据
            log.info("[kb-sync][{} seg={} knowledge={} perm={} sortTime={} → 跳过（{}）]",
                    type, segmentId, knowledgeId, permVersion, sortTime, gate);
            return;
        }

        // 5) Milvus：可用才写（不可用只记日志，不阻断 ES）
        if (deleting) {
            try {
                MilvusSyncService.SyncOutcome outcome = milvusSyncService.applyDelete(event);
                log.info("[kb-sync][Milvus delete seg={} → {}]", segmentId, outcome);
            } catch (Exception ex) {
                log.error("[kb-sync][Milvus 删除失败 seg={}，向上抛出触发重试] seg={}", segmentId, ex.toString());
                throw ex;
            }
        } else {
            List<Float> vector = embed(knowledge, segment.getContent());
            List<Long> deptIds = queryDeptIds(tenantId, knowledgeId);
            boolean deptAll = !"CUSTOM".equalsIgnoreCase(asString(knowledge.get("dept_scope_mode")));
            MilvusSyncService.UpsertPayload upsertPayload = new MilvusSyncService.UpsertPayload(
                    vector, deptAll, deptIds);
            try {
                MilvusSyncService.SyncOutcome outcome = milvusSyncService.applyUpsert(event, upsertPayload);
                log.info("[kb-sync][Milvus upsert seg={} → {}]", segmentId, outcome);
            } catch (Exception ex) {
                log.error("[kb-sync][Milvus 写入失败 seg={}，向上抛出触发重试] seg={}", segmentId, ex.toString());
                throw ex;
            }
        }

        // 6) ES：同为幂等 upsert/delete，失败走 ES 服务自己的重试队列，不影响 Milvus 已提交结果
        if (deleting) {
            elasticsearchIndexService.deleteSegment(segmentId);
        } else {
            elasticsearchIndexService.syncSegment(tenantId, segment);
        }
        log.info("[kb-sync][done] type={} seg={} knowledge={} perm={} deptAll={}",
                type, segmentId, knowledgeId, permVersion, !deleting && isDeptAll(knowledge));
    }

    private boolean isDeptAll(Map<String, Object> knowledge) {
        return !"CUSTOM".equalsIgnoreCase(asString(knowledge.get("dept_scope_mode")));
    }

    private Map<String, Object> queryKnowledge(Long tenantId, Long knowledgeId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, dept_scope_mode, perm_version, embedding_model_id FROM ai_knowledge "
                        + "WHERE id = ? AND tenant_id = ? AND deleted = 0", knowledgeId, tenantId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private AiKnowledgeSegmentDO querySegment(Long tenantId, Long segmentId) {
        List<AiKnowledgeSegmentDO> rows = jdbcTemplate.query(
                "SELECT id, knowledge_id, document_id, content, status, update_time FROM ai_knowledge_segment "
                        + "WHERE id = ? AND tenant_id = ? AND deleted = 0",
                (rs, i) -> {
                    AiKnowledgeSegmentDO segment = new AiKnowledgeSegmentDO();
                    segment.setId(rs.getLong("id"));
                    segment.setKnowledgeId(rs.getLong("knowledge_id"));
                    segment.setDocumentId(rs.getLong("document_id"));
                    segment.setContent(rs.getString("content"));
                    segment.setStatus(rs.getInt("status"));
                    Timestamp ts = rs.getTimestamp("update_time");
                    segment.setUpdateTime(ts == null ? null : ts.toLocalDateTime());
                    return segment;
                }, segmentId, tenantId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<Long> queryDeptIds(Long tenantId, Long knowledgeId) {
        List<Long> deptIds = new ArrayList<>(jdbcTemplate.queryForList(
                "SELECT dept_id FROM ai_knowledge_dept WHERE knowledge_id = ? AND tenant_id = ? AND deleted = 0",
                Long.class, knowledgeId, tenantId));
        return deptIds;
    }

    private List<Float> embed(Map<String, Object> knowledge, String content) {
        Long embeddingModelId = asLong(knowledge.get("embedding_model_id"));
        EmbeddingModel embeddingModel = modelService.getEmbeddingModel(embeddingModelId);
        float[] values = embeddingModel.embed(content);
        List<Float> vector = new ArrayList<>(values.length);
        for (float v : values) {
            vector.add(v);
        }
        return vector;
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null || StrUtil.isBlank(String.valueOf(value))) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private long asLongOrZero(Object value) {
        Long v = asLong(value);
        return v == null ? 0L : v;
    }

}