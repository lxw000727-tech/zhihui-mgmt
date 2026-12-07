package cn.iocoder.yudao.module.ai.framework.retrieval;

import cn.iocoder.yudao.framework.mq.core.MqConstants;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.CustomExchange;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 知识库索引同步的 MQ 拓扑（阶段二第 3 部分）。
 *
 * <p><b>为什么用一致性哈希交换机</b>：增量同步要求同一 {@code (tenant_id, knowledge_id)}
 * 的事件串行处理，否则并发时会「旧事件后写覆盖新数据」。
 * 一致性哈希按 {@code x-kb-key} 头把这个键固定到同一个队列，
 * 配合单消费者（concurrency=1）天然实现同键串行；多实例扩展时每实例一个队列，
 * 同一键仍然只落一个队列、被一个消费者处理，<b>不依赖 JVM 锁</b>。
 *
 * @author 智慧管理平台
 */
@Configuration
public class KbSyncMqConfiguration {

    /** 一致性哈希交换机（durable） */
    public static final String EXCHANGE = "tuopu.mq.kb-sync";
    /** 增量同步队列（单消费者） */
    public static final String QUEUE = "tuopu.ai.kb-sync";
    /** 死信队列 */
    public static final String DLQ = "tuopu.ai.kb-sync.dlq";
    /** 路由键（仅用于排查，一致性哈希实际按 hash-header 分片） */
    public static final String ROUTING_KEY = MqConstants.routingKey("kb.segment.sync");
    /** 分片键请求头（保留说明；实际分片用 routing key，见下方 {@link #shardKey}） */
    public static final String HASH_HEADER = "x-kb-key";
    /** 绑定权重（单队列时无实际作用，多队列时按权重分流） */
    private static final String BINDING_WEIGHT = "100";

    @Bean
    public CustomExchange kbSyncExchange() {
        // 不配 hash-header：x-consistent-hash 默认按 **routing key** 做哈希，
        // 我们把 routing key 直接设成 "tenantId:knowledgeId"，同库事件必落同一队列
        return new CustomExchange(EXCHANGE, "x-consistent-hash", true, false);
    }

    @Bean
    public Queue kbSyncQueue() {
        return QueueBuilder.durable(QUEUE)
                .deadLetterExchange(MqConstants.EXCHANGE_DLX)
                .deadLetterRoutingKey(DLQ)
                .build();
    }

    @Bean
    public Queue kbSyncDlq() {
        return QueueBuilder.durable(DLQ).build();
    }

    @Bean
    public Binding kbSyncBinding(Queue kbSyncQueue, CustomExchange kbSyncExchange) {
        return new Binding(QUEUE, Binding.DestinationType.QUEUE, EXCHANGE, BINDING_WEIGHT, null);
    }

    @Bean
    public Binding kbSyncDlqBinding(Queue kbSyncDlq, DirectExchange tuopuMqDlxExchange) {
        return new Binding(DLQ, Binding.DestinationType.QUEUE, MqConstants.EXCHANGE_DLX, DLQ, null);
    }

    /** 分片键：租户 + 知识库，保证同库事件串行 */
    public static String shardKey(Long tenantId, Long knowledgeId) {
        return tenantId + ":" + knowledgeId;
    }

}