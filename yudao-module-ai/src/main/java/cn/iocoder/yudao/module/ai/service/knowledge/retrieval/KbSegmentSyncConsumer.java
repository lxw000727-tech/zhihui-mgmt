package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.mq.core.MqEventEnvelope;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.ai.framework.retrieval.KbSyncMqConfiguration;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * 知识库索引同步消费端入口（阶段二第 3 部分）。
 *
 * <p><b>单消费者</b>（{@code concurrency = "1"}）：一致性哈希已把同一
 * {@code tenantId:knowledgeId} 固定到本队列，配合单消费者即同键串行；
 * 多实例部署时每个实例一个队列（同一个一致性哈希交换机），同键仍只被一个消费者处理。
 *
 * @author 智慧管理平台
 */
@Slf4j
@Component
public class KbSegmentSyncConsumer {

    @Resource
    private KbSegmentSyncHandler handler;

    @RabbitListener(queues = KbSyncMqConfiguration.QUEUE, concurrency = "1")
    public void onMessage(MqEventEnvelope envelope) {
        if (envelope == null || StrUtil.isBlank(envelope.getEventKey())) {
            log.error("[kb-sync][收到空事件或缺少 eventKey，丢弃]");
            return;
        }
        Long tenantId = envelope.getTenantId();
        if (tenantId == null) {
            log.error("[kb-sync][事件 {} 缺少 tenantId，拒绝处理]", envelope.getEventKey());
            return;
        }
        // 异常向上抛：容器重试 3 次 → 仍失败则按队列 dead-letter 参数进死信
        TenantUtils.execute(tenantId, () -> {
            try {
                handler.handle(envelope);
            } catch (RuntimeException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        });
    }

}