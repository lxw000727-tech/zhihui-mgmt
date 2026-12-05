package cn.iocoder.yudao.module.mq.service.outbox;

import cn.iocoder.yudao.framework.mq.core.MqConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 发件箱写入请求。
 *
 * @author 拓普 ERP
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MqOutboxAppend {

    /** 业务类型，决定默认 routing key */
    private String bizType;

    /** 业务主键 */
    private String bizId;

    /**
     * 事件幂等键。调用方必须提供稳定值（同一业务事件多次调用要传同一个 key），
     * 否则幂等闸门失效。
     */
    private String eventKey;

    /** 业务负载 */
    private Map<String, Object> payload;

    /** 目标交换机；为空走默认 topic 交换机 */
    private String exchange;

    /** 路由键；为空走 {@code tuopu.mq.<bizType>} */
    private String routingKey;

    public String resolveExchange() {
        return exchange == null || exchange.isBlank() ? MqConstants.EXCHANGE_TOPIC : exchange;
    }

    public String resolveRoutingKey() {
        if (routingKey != null && !routingKey.isBlank()) {
            return routingKey;
        }
        return MqConstants.routingKey(bizType);
    }

}