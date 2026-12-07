package cn.iocoder.yudao.module.erp.service.sale.mq;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.mq.core.MqEventEnvelope;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.erp.framework.mq.ErpShipmentNotifyMqConfiguration;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * 发运通知消费端入口（薄壳）：只负责校验、还原租户、把异常抛给容器。
 *
 * <p>失败处理：容器重试（application.yaml 的 listener retry）后 reject 且不 requeue，
 * 由队列 dead-letter 参数转投 {@code tuopu.erp.shipment-notify.dlq}。
 *
 * @author 智慧管理平台
 */
@Slf4j
@Component
public class ShipmentNotifyConsumer {

    @Resource
    private ShipmentNotifyHandler handler;

    @RabbitListener(queues = ErpShipmentNotifyMqConfiguration.QUEUE)
    public void onMessage(MqEventEnvelope envelope) {
        if (envelope == null || StrUtil.isBlank(envelope.getEventKey())) {
            log.error("[onMessage][收到空事件或缺少 eventKey，直接丢弃]");
            return;
        }
        Long tenantId = envelope.getTenantId();
        if (tenantId == null) {
            // 没有租户就无法隔离数据，宁可丢弃也不能猜（outbox 侧仍可追溯）
            log.error("[onMessage][事件 {} 缺少 tenantId，拒绝处理]", envelope.getEventKey());
            return;
        }
        // 还原租户上下文：通知表与角色成员查询都依赖它；异常向上抛由容器重试/进死信
        TenantUtils.execute(tenantId, () -> handler.handle(envelope));
    }

}