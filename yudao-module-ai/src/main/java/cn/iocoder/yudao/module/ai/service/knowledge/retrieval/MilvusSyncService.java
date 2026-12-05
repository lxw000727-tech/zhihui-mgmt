package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.framework.retrieval.MilvusNativeProperties;
import io.milvus.client.MilvusServiceClient;
import io.milvus.param.R;
import io.milvus.param.dml.DeleteParam;
import io.milvus.param.dml.InsertParam;
import io.milvus.param.dml.UpsertParam;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Milvus 增量同步（ISSUE-113）：排序键 ⇒ 水位 ⇒ tombstone ⇒ 落后事件拒绝。
 *
 * <h2>排序键与水位</h2>
 * 事件按 {@code (perm_version, segment_updated_at, event_id)} 字典序比较；同一知识库维护一条持久化水位
 * （表 {@code ai_kb_milvus_sync_watermark}）。事件键 ≤ 水位的：
 * <ul>
 *   <li>完全相等 → {@link SyncOutcome#DUPLICATE_IGNORED}（幂等）；</li>
 *   <li>严格小于 → {@link SyncOutcome#STALE_REJECTED}（乱序/落后版本，**直接拒绝不写 Milvus**，并计入拒绝日志与指标）。</li>
 * </ul>
 *
 * <h2>删除与 tombstone</h2>
 * 删除事件先写 tombstone（唯一键 segment_id），再删 Milvus 实体、再推进水位；顺序保证“删除不丢”。
 * tombstone 保留策略：默认 7 天（{@code expire_time}），到期由清理任务删除；整库重建后可提前清理
 * （重建为新集合，旧集合保留供回滚，tombstone 在新集合生效前仍有效）。
 *
 * <h2>进程重启恢复</h2>
 * 水位只存 DB，进程重启后重新加载；不依赖内存状态。
 */
@Slf4j
public class MilvusSyncService {

    /** 同步事件类型 */
    public enum EventType { UPSERT, DELETE }

    /** 同步结果：调用方据此判断是否已落地 */
    public enum SyncOutcome {
        APPLIED,            // 已写入/删除并推进水位
        DUPLICATE_IGNORED,  // 与水位完全相同的事件（幂等）
        STALE_REJECTED,     // 落后于水位（乱序/旧版本），拒绝
        TOMBSTONED          // 删除事件已落墓碑并删除实体
    }

    /** 同步事件（排序键三要素 + 业务负载） */
    public record SyncEvent(Long tenantId, Long knowledgeId, Long segmentId, EventType type,
                            long permVersion, long segmentUpdatedAt, String eventId) {
        /** 排序键比较：>0 表示比 another 新 */
        int compareTo(SyncEvent other) {
            int c = Long.compare(permVersion, other.permVersion);
            if (c != 0) {
                return c;
            }
            c = Long.compare(segmentUpdatedAt, other.segmentUpdatedAt);
            if (c != 0) {
                return c;
            }
            return eventId == null ? (other.eventId == null ? 0 : -1)
                    : eventId.compareTo(other.eventId == null ? "" : other.eventId);
        }
    }

    /** 事件负载：写入 Milvus 所需的向量与元数据（删除事件不需要） */
    public record UpsertPayload(List<Float> vector, boolean deptAll, List<Long> deptIds) {
    }

    @Getter
    public static final class Watermark {
        private final long permVersion;
        private final long segmentUpdatedAt;
        private final String eventId;

        Watermark(long permVersion, long segmentUpdatedAt, String eventId) {
            this.permVersion = permVersion;
            this.segmentUpdatedAt = segmentUpdatedAt;
            this.eventId = eventId;
        }

        SyncEvent asEvent(Long tenantId, Long knowledgeId) {
            return new SyncEvent(tenantId, knowledgeId, null, EventType.UPSERT, permVersion, segmentUpdatedAt, eventId);
        }
    }

    private static final long TOMBSTONE_RETENTION_DAYS = 7L;

    private final JdbcTemplate jdbcTemplate;
    private final MilvusServiceClient client;
    private final String targetAlias;

    public MilvusSyncService(JdbcTemplate jdbcTemplate, MilvusServiceClient client, String targetAlias) {
        this.jdbcTemplate = jdbcTemplate;
        this.client = client;
        this.targetAlias = targetAlias;
    }

    /** 读取水位（无记录返回 null；进程重启后照常从 DB 恢复） */
    public Watermark loadWatermark(Long tenantId, Long knowledgeId) {
        List<Watermark> rows = jdbcTemplate.query(
                "SELECT perm_version, segment_updated_at, event_id FROM ai_kb_milvus_sync_watermark "
                        + "WHERE tenant_id = ? AND knowledge_id = ?",
                (rs, i) -> new Watermark(rs.getLong(1), rs.getLong(2), rs.getString(3)), tenantId, knowledgeId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 应用 Upsert 事件：先判重/判旧，再写 Milvus，最后推进水位（同一 DB 事务写水位）。
     */
    public SyncOutcome applyUpsert(SyncEvent event, UpsertPayload payload) throws Exception {
        SyncOutcome gate = gate(event);
        if (gate != SyncOutcome.APPLIED) {
            return gate;
        }
        upsertEntity(event, payload);
        advanceWatermark(event, false);
        log.info("[milvus-sync][APPLIED upsert] knowledge={} segment={} perm={} updatedAt={} event={}",
                event.knowledgeId(), event.segmentId(), event.permVersion(), event.segmentUpdatedAt(),
                event.eventId());
        return SyncOutcome.APPLIED;
    }

    /** 应用删除事件：墓碑 → 删实体 → 推进水位 */
    public SyncOutcome applyDelete(SyncEvent event) throws Exception {
        SyncOutcome gate = gate(event);
        if (gate != SyncOutcome.APPLIED) {
            return gate;
        }
        writeTombstone(event);
        deleteEntity(event.segmentId());
        advanceWatermark(event, true);
        log.info("[milvus-sync][TOMBSTONED] knowledge={} segment={} perm={} updatedAt={} event={}",
                event.knowledgeId(), event.segmentId(), event.permVersion(), event.segmentUpdatedAt(),
                event.eventId());
        return SyncOutcome.TOMBSTONED;
    }

    /** 判重/判旧：相等 → 幂等忽略；落后 → 拒绝 */
    public SyncOutcome gate(SyncEvent event) {
        Watermark watermark = loadWatermark(event.tenantId(), event.knowledgeId());
        if (watermark == null) {
            return SyncOutcome.APPLIED;
        }
        int cmp = event.compareTo(watermark.asEvent(event.tenantId(), event.knowledgeId()));
        if (cmp == 0) {
            return SyncOutcome.DUPLICATE_IGNORED;
        }
        if (cmp < 0) {
            log.warn("[milvus-sync][STALE_REJECTED] knowledge={} segment={} perm={} updatedAt={} event={} "
                            + "watermark=({},{},{})", event.knowledgeId(), event.segmentId(), event.permVersion(),
                    event.segmentUpdatedAt(), event.eventId(), watermark.getPermVersion(),
                    watermark.getSegmentUpdatedAt(), watermark.getEventId());
            return SyncOutcome.STALE_REJECTED;
        }
        return SyncOutcome.APPLIED;
    }

    private void upsertEntity(SyncEvent event, UpsertPayload payload) throws Exception {
        List<InsertParam.Field> fields = new ArrayList<>();
        fields.add(new InsertParam.Field(NativeMilvusRetrievalService.FIELD_ID, List.of(event.segmentId())));
        fields.add(new InsertParam.Field(NativeMilvusRetrievalService.FIELD_VECTOR, List.of(payload.vector())));
        fields.add(new InsertParam.Field(NativeMilvusRetrievalService.FIELD_TENANT, List.of(event.tenantId())));
        fields.add(new InsertParam.Field(NativeMilvusRetrievalService.FIELD_KNOWLEDGE,
                List.of(event.knowledgeId())));
        fields.add(new InsertParam.Field(NativeMilvusRetrievalService.FIELD_DEPT_ALL, List.of(payload.deptAll())));
        fields.add(new InsertParam.Field(NativeMilvusRetrievalService.FIELD_DEPT_IDS, List.of(payload.deptIds())));
        fields.add(new InsertParam.Field(NativeMilvusRetrievalService.FIELD_PERM, List.of(event.permVersion())));
        fields.add(new InsertParam.Field(NativeMilvusRetrievalService.FIELD_STATUS, List.of(0L)));
        R<io.milvus.grpc.MutationResult> result = client.upsert(UpsertParam.newBuilder()
                .withCollectionName(targetAlias).withFields(fields).build());
        if (result.getStatus() != 0) {
            throw new RetrievalEngineException(RetrievalInfraCode.INFRA_UNAVAILABLE,
                    "sync upsert failed status=" + result.getStatus());
        }
    }

    private void deleteEntity(Long segmentId) throws Exception {
        R<io.milvus.grpc.MutationResult> result = client.delete(DeleteParam.newBuilder()
                .withCollectionName(targetAlias)
                .withExpr(NativeMilvusRetrievalService.FIELD_ID + " == " + segmentId).build());
        if (result.getStatus() != 0) {
            throw new RetrievalEngineException(RetrievalInfraCode.INFRA_UNAVAILABLE,
                    "sync delete failed status=" + result.getStatus());
        }
    }

    private void writeTombstone(SyncEvent event) {
        // 过期时间在 Java 侧算好再落库：避免 DATE_ADD(NOW(), INTERVAL ? DAY) 这类
        // 厂商私有语法，测试用的 H2（MySQL 兼容模式）也能跑同一段代码
        java.time.LocalDateTime expireTime =
                java.time.LocalDateTime.now().plusDays(TOMBSTONE_RETENTION_DAYS);
        jdbcTemplate.update("INSERT INTO ai_kb_milvus_tombstone "
                        + "(tenant_id, knowledge_id, segment_id, perm_version, segment_updated_at, event_id, expire_time) "
                        + "VALUES (?,?,?,?,?,?,?) "
                        + "ON DUPLICATE KEY UPDATE perm_version = VALUES(perm_version), "
                        + "segment_updated_at = VALUES(segment_updated_at), event_id = VALUES(event_id), "
                        + "expire_time = VALUES(expire_time)",
                event.tenantId(), event.knowledgeId(), event.segmentId(), event.permVersion(),
                event.segmentUpdatedAt(), event.eventId(), expireTime);
    }

    /**
     * 推进水位。
     *
     * <p><b>条件推进</b>（阶段二第 3 部分）：只有本次事件的排序键严格大于库中现值才更新，
     * 否则保持原值。这是<b>防御纵深</b>——它只防水位被旧事件回退，<b>不防数据覆盖</b>；
     * 防覆盖的主防线是消费端按 {@code (tenant_id, knowledge_id)} 分区串行
     * （一致性哈希交换机 + 单消费者 + 分布式锁）。
     */
    private void advanceWatermark(SyncEvent event, boolean deleted) {
        // 1) 条件更新：新事件必须比库里旧值更新
        int updated = jdbcTemplate.update("UPDATE ai_kb_milvus_sync_watermark "
                        + "SET perm_version = ?, segment_updated_at = ?, event_id = ? "
                        + "WHERE tenant_id = ? AND knowledge_id = ? AND ("
                        + "  perm_version < ? "
                        + "  OR (perm_version = ? AND segment_updated_at < ?) "
                        + "  OR (perm_version = ? AND segment_updated_at = ? AND event_id < ?))",
                event.permVersion(), event.segmentUpdatedAt(), event.eventId(),
                event.tenantId(), event.knowledgeId(),
                event.permVersion(), event.permVersion(), event.segmentUpdatedAt(),
                event.permVersion(), event.segmentUpdatedAt(), event.eventId());
        // 2) 没有行（首次）或条件不成立时尝试插入；并发下唯一键会挡住重复
        if (updated == 0) {
            try {
                jdbcTemplate.update("INSERT INTO ai_kb_milvus_sync_watermark "
                                + "(tenant_id, knowledge_id, perm_version, segment_updated_at, event_id) "
                                + "VALUES (?,?,?,?,?)",
                        event.tenantId(), event.knowledgeId(), event.permVersion(), event.segmentUpdatedAt(),
                        event.eventId());
            } catch (org.springframework.dao.DuplicateKeyException ignored) {
                // 已存在且值更新（或并发抢先）：保持库中更新值，不回退
                log.debug("[milvus-sync][watermark keep] knowledge={} 库中已有更新的水位",
                        event.knowledgeId());
            }
        }
        if (deleted) {
            // 删除事件：墓碑即水位旁证，供重建时判定“源库已不存在”
            log.debug("[milvus-sync] tombstone+watermark advanced knowledge={} segment={}",
                    event.knowledgeId(), event.segmentId());
        }
    }

    /** tombstone 清理：删除过期记录（保留策略 7 天） */
    /**
     * 定时清理过期墓碑（阶段二关段条件补接线）。
     *
     * <p>墓碑保留 7 天用于重建时判定「源库已不存在」；到期必须清掉，否则表会无限增长。
     * 周期与既有清理任务风格一致（整点后的第 10 分钟），避开整点高峰。
     *
     * <p>方法体只做调度外壳：异常吞掉并记日志（定时任务不能因单次失败停摆），
     * 真正的清理逻辑仍在 {@link #purgeExpiredTombstones()}，可被测试/运维直接调用。
     */
    @org.springframework.scheduling.annotation.Scheduled(cron = "0 10 * * * ?")
    public void scheduledPurgeExpiredTombstones() {
        try {
            int purged = purgeExpiredTombstones();
            if (purged > 0) {
                log.info("[milvus-sync][定时清理过期墓碑] 删除 {} 条", purged);
            }
        } catch (Exception ex) {
            log.error("[milvus-sync][定时清理过期墓碑失败]", ex);
        }
    }

    /** 清理过期墓碑（保留策略 7 天），返回删除行数 */
    public int purgeExpiredTombstones() {
        return jdbcTemplate.update("DELETE FROM ai_kb_milvus_tombstone WHERE expire_time < NOW()");
    }

    /** 测试/运维：读取 tombstone 是否存在 */
    public boolean hasTombstone(Long segmentId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_kb_milvus_tombstone WHERE segment_id = ?", Integer.class, segmentId);
        return count != null && count > 0;
    }

    public String targetAlias() {
        return targetAlias;
    }
}