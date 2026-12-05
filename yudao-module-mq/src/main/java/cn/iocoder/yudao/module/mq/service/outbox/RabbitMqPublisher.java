package cn.iocoder.yudao.module.mq.service.outbox;

import cn.iocoder.yudao.framework.mq.core.MqConstants;
import cn.iocoder.yudao.framework.mq.core.MqEventEnvelope;
import cn.iocoder.yudao.module.mq.dal.dataobject.outbox.MqOutboxDO;
import cn.iocoder.yudao.module.mq.framework.outbox.MqOutboxProperties;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * RabbitMQ 传输实现：持久化消息 + publisher confirm。
 *
 * <p>确认语义：只有 broker 回了 ack 才算成功；nack / 无响应超时都抛异常，
 * 交给发件箱走退避重试。<b>宁可重投，不可静默丢</b>——消费端有幂等台账兜底。
 *
 * @author 拓普 ERP
 */
@Slf4j
@Component
public class RabbitMqPublisher implements MqPublisher {

    @Resource
    private RabbitTemplate rabbitTemplate;
    @Resource
    private MqOutboxProperties properties;

    @Override
    public void publish(MqOutboxDO row, MqEventEnvelope envelope) throws Exception {
        CorrelationData correlation = new CorrelationData(row.getEventKey());
        rabbitTemplate.convertAndSend(row.getExchangeName(), row.getRoutingKey(), envelope, message -> {
            var props = message.getMessageProperties();
            props.setMessageId(row.getEventKey());
            props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            props.setHeader(MqConstants.HEADER_EVENT_KEY, row.getEventKey());
            props.setHeader(MqConstants.HEADER_BIZ_TYPE, row.getBizType());
            props.setHeader(MqConstants.HEADER_BIZ_ID, row.getBizId());
            props.setHeader(MqConstants.HEADER_TENANT_ID, row.getTenantId());
            props.setHeader(MqConstants.HEADER_TRACE_ID, row.getTraceId());
            props.setHeader(MqConstants.HEADER_ATTEMPT, row.getRetryCount() + 1);
            return message;
        }, correlation);

        CorrelationData.Confirm confirm = correlation.getFuture()
                .get(properties.getConfirmTimeoutMs(), TimeUnit.MILLISECONDS);
        if (confirm == null) {
            throw new IllegalStateException("broker 未返回 publisher confirm（" + properties.getConfirmTimeoutMs() + "ms）");
        }
        if (!confirm.isAck()) {
            // 注意：unroutable 也会以 ack=false + reason 的形式回来（交换机存在但没有绑定队列）
            throw new IllegalStateException("broker nack: " + confirm.getReason());
        }
    }

}