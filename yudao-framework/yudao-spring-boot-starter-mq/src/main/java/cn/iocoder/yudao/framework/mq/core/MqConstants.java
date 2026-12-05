package cn.iocoder.yudao.framework.mq.core;

/**
 * RabbitMQ 相关常量：交换机 / 路由键 / header 约定。
 *
 * <p>本批（阶段二）落地 outbox 投递，业务事件统一走 topic 交换机；
 * 需要按业务主键保序的场景（如知识库分段同步）走 consistent-hash 交换机，
 * 由调用方在 outbox 行里显式指定 exchange，不在此硬编码。
 *
 * @author 拓普 ERP
 */
public final class MqConstants {

    /**
     * 默认业务事件 topic 交换机（持久化、非自动删除）
     */
    public static final String EXCHANGE_TOPIC = "tuopu.mq.topic";

    /**
     * 默认死信交换机：消费端 nack(requeue=false) 后落到这里，便于排查
     */
    public static final String EXCHANGE_DLX = "tuopu.mq.dlx";

    /**
     * 默认 routing key 前缀，完整 routing key 为 {@code tuopu.mq.<bizType>}
     */
    public static final String ROUTING_KEY_PREFIX = "tuopu.mq.";

    // ========== header 约定 ==========

    /** 事件幂等键（消费端据此去重） */
    public static final String HEADER_EVENT_KEY = "x-event-key";
    /** 业务类型 */
    public static final String HEADER_BIZ_TYPE = "x-biz-type";
    /** 业务主键 */
    public static final String HEADER_BIZ_ID = "x-biz-id";
    /** 租户编号（消费端据此设置租户上下文） */
    public static final String HEADER_TENANT_ID = "x-tenant-id";
    /** 链路编号（写入 MDC，便于串起生产与消费） */
    public static final String HEADER_TRACE_ID = "x-trace-id";
    /** 同一事件的投递次数（从 1 开始，含首次） */
    public static final String HEADER_ATTEMPT = "x-attempt";

    private MqConstants() {
    }

    /** 拼默认 routing key */
    public static String routingKey(String bizType) {
        return ROUTING_KEY_PREFIX + bizType;
    }

}