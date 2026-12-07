package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.framework.retrieval.KbSyncMqConfiguration;
import cn.iocoder.yudao.module.mq.service.outbox.MqOutboxAppend;
import cn.iocoder.yudao.module.mq.service.outbox.MqOutboxService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * 知识库分段变更事件的生产端（阶段二第 3 部分）。
 *
 * <p>只写 outbox，由独立投递器送到一致性哈希交换机；同一 {@code tenantId:knowledgeId}
 * 的 routing key 保证落同一队列、被同一消费者串行处理。
 *
 * <p>事件只作「触发信号」：消费端以 <b>MySQL 当前状态为真相源</b> 重建这一条，
 * 因此乱序/重复投递都不会把旧内容写回去。
 *
 * @author 智慧管理平台
 */
@Slf4j
@Service
public class KbSegmentSyncEventPublisher {

    public static final String BIZ_TYPE = "kb.segment.sync";

    @Resource
    private MqOutboxService outboxService;

    /**
     * 分段新增/修改：消费端会重新读 DB 内容并向量化
     *
     * @param segUpdatedAtEpochMs 排序键之一的「分段更新时间」（毫秒）；取库中 update_time 更稳，
     *                            调用方通常传 {@code System.currentTimeMillis()}
     */
    public void publishUpsert(Long knowledgeId, Long segmentId, long segUpdatedAtEpochMs) {
        publish("UPSERT", knowledgeId, segmentId, segUpdatedAtEpochMs);
    }

    /**
     * 分段删除：DB 已不存在，消费端按删除处理（墓碑 + 双引擎删除）
     */
    public void publishDelete(Long knowledgeId, Long segmentId, long segUpdatedAtEpochMs) {
        publish("DELETE", knowledgeId, segmentId, segUpdatedAtEpochMs);
    }

    private void publish(String type, Long knowledgeId, Long segmentId, long segUpdatedAtEpochMs) {
        Long tenantId = TenantContextHolder.getTenantId();
        if (tenantId == null || knowledgeId == null || segmentId == null) {
            // 没有租户/主键就无法分区与隔离，宁可不发（写库本身已成功，索引落后由补跑兜底）
            log.warn("[publishKbSync][缺少 tenantId/knowledgeId/segmentId，跳过：tenant={} kb={} seg={}]",
                    tenantId, knowledgeId, segmentId);
            return;
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("type", type);
        payload.put("tenantId", tenantId);
        payload.put("knowledgeId", knowledgeId);
        payload.put("segmentId", segmentId);
        payload.put("segUpdatedAt", segUpdatedAtEpochMs);
        String eventKey = "kb-seg:" + segmentId + ":" + type + ":" + segUpdatedAtEpochMs;
        outboxService.append(MqOutboxAppend.builder()
                .bizType(BIZ_TYPE)
                .bizId(String.valueOf(segmentId))
                .eventKey(eventKey)
                .exchange(KbSyncMqConfiguration.EXCHANGE)
                // routing key 即分片键：一致性哈希按它选队列
                .routingKey(KbSyncMqConfiguration.shardKey(tenantId, knowledgeId))
                .payload(payload)
                .build());
        log.debug("[publishKbSync][{} kb={} seg={} key={}]", type, knowledgeId, segmentId, eventKey);
    }

}