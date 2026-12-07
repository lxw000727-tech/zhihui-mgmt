package cn.iocoder.yudao.module.erp.service.sale;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.mq.core.MqEventEnvelope;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 销售订单导入消费端：收到任务事件后逐行建单。
 *
 * @author 智慧管理平台
 */
@Slf4j
@Component
public class ErpSaleOrderImportConsumer {

    @Resource
    private ErpSaleOrderImportService importService;

    @RabbitListener(queues = ErpSaleOrderImportMqConfiguration.QUEUE, concurrency = "1")
    public void onMessage(MqEventEnvelope envelope) {
        if (envelope == null || StrUtil.isBlank(envelope.getEventKey())) {
            log.error("[sale-order-import][收到空事件，丢弃]");
            return;
        }
        Long tenantId = envelope.getTenantId();
        Map<String, Object> payload = envelope.getPayload();
        Long taskId = payload == null || payload.get("taskId") == null
                ? null : Long.parseLong(String.valueOf(payload.get("taskId")));
        if (tenantId == null || taskId == null) {
            log.error("[sale-order-import][事件 {} 缺少 tenantId/taskId，拒绝处理]", envelope.getEventKey());
            return;
        }
        TenantUtils.execute(tenantId, () -> importService.process(taskId));
    }

}