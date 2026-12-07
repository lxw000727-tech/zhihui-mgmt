package cn.iocoder.yudao.module.erp.framework.mq;

import cn.iocoder.yudao.framework.mq.core.MqConstants;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 发运通知的队列拓扑（阶段二第 2 部分）。
 *
 * <p>主队列绑定业务 topic 交换机；消费失败达重试上限后由 broker 按
 * {@code x-dead-letter-*} 参数转投死信交换机，便于人工补偿（不静默丢）。
 *
 * @author 智慧管理平台
 */
@Configuration
public class ErpShipmentNotifyMqConfiguration {

    /** 主队列：发运通知消费 */
    public static final String QUEUE = "tuopu.erp.shipment-notify";
    /** 死信队列 */
    public static final String DLQ = "tuopu.erp.shipment-notify.dlq";
    /** 路由键：发运单状态变更 */
    public static final String ROUTING_KEY = MqConstants.routingKey("shipment.status.changed");

    @Bean
    public Queue erpShipmentNotifyQueue() {
        return QueueBuilder.durable(QUEUE)
                .deadLetterExchange(MqConstants.EXCHANGE_DLX)
                .deadLetterRoutingKey(DLQ)
                .build();
    }

    @Bean
    public Queue erpShipmentNotifyDlq() {
        return QueueBuilder.durable(DLQ).build();
    }

    @Bean
    public Binding erpShipmentNotifyBinding(Queue erpShipmentNotifyQueue, TopicExchange tuopuMqTopicExchange) {
        return BindingBuilder.bind(erpShipmentNotifyQueue).to(tuopuMqTopicExchange).with(ROUTING_KEY);
    }

    @Bean
    public Binding erpShipmentNotifyDlqBinding(Queue erpShipmentNotifyDlq, DirectExchange tuopuMqDlxExchange) {
        return BindingBuilder.bind(erpShipmentNotifyDlq).to(tuopuMqDlxExchange).with(DLQ);
    }

}