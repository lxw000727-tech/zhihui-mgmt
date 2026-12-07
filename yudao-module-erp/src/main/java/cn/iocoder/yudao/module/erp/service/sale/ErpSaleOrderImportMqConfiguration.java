package cn.iocoder.yudao.module.erp.service.sale;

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
 * 销售订单导入的 MQ 拓扑（阶段二第 4 部分）。
 *
 * @author 智慧管理平台
 */
@Configuration
public class ErpSaleOrderImportMqConfiguration {

    public static final String BIZ_TYPE = "sale-order.import";
    public static final String QUEUE = "tuopu.erp.sale-order-import";
    public static final String DLQ = "tuopu.erp.sale-order-import.dlq";
    public static final String ROUTING_KEY = MqConstants.routingKey(BIZ_TYPE);

    @Bean
    public Queue erpSaleOrderImportQueue() {
        return QueueBuilder.durable(QUEUE)
                .deadLetterExchange(MqConstants.EXCHANGE_DLX)
                .deadLetterRoutingKey(DLQ)
                .build();
    }

    @Bean
    public Queue erpSaleOrderImportDlq() {
        return QueueBuilder.durable(DLQ).build();
    }

    @Bean
    public Binding erpSaleOrderImportBinding(Queue erpSaleOrderImportQueue,
                                             TopicExchange tuopuMqTopicExchange) {
        return BindingBuilder.bind(erpSaleOrderImportQueue).to(tuopuMqTopicExchange).with(ROUTING_KEY);
    }

    @Bean
    public Binding erpSaleOrderImportDlqBinding(Queue erpSaleOrderImportDlq,
                                                DirectExchange tuopuMqDlxExchange) {
        return BindingBuilder.bind(erpSaleOrderImportDlq).to(tuopuMqDlxExchange).with(DLQ);
    }

}