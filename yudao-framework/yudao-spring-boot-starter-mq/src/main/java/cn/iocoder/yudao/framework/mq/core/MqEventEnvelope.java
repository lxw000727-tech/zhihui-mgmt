package cn.iocoder.yudao.framework.mq.core;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 业务事件信封：outbox 行投递到 MQ 时的消息体。
 *
 * <p>消费端用它拿到租户、幂等键与链路，再读 {@link #payload} 做业务处理。
 * 信封字段刻意与 outbox 表列一一对应，方便排障时「表里一行 = 线上一条消息」。
 *
 * @author 智慧管理平台
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MqEventEnvelope implements Serializable {

    /** 事件幂等键，全局唯一（含租户维度） */
    private String eventKey;
    /** 业务类型，如 shipment.status.changed */
    private String bizType;
    /** 业务主键，如发运单 id */
    private String bizId;
    /** 租户编号 */
    private Long tenantId;
    /** 链路编号，可为空串 */
    private String traceId;
    /** 事件发生时间（业务侧写入时刻，不是投递时刻） */
    private LocalDateTime occurredTime;
    /** 业务负载 */
    private Map<String, Object> payload;

}