package cn.iocoder.yudao.module.mq.service.outbox;

/**
 * 发件箱写入入口。
 *
 * <p><b>必须在业务数据库事务内调用</b>：它与业务数据同库同事务，
 * 业务回滚则这行一起回滚，天然满足「不投递未提交的业务」。
 *
 * @author 拓普 ERP
 */
public interface MqOutboxService {

    /**
     * 写入一条待投递事件。
     *
     * <p>幂等：同一 {@code eventKey} 重复调用只会产生一行，返回既有行 id。
     *
     * @return 发件箱行 id
     */
    Long append(MqOutboxAppend append);

    /**
     * 便捷写法：默认交换机 + 默认 routing key。
     */
    default Long append(String bizType, String bizId, String eventKey,
                        java.util.Map<String, Object> payload) {
        return append(MqOutboxAppend.builder().bizType(bizType).bizId(bizId)
                .eventKey(eventKey).payload(payload).build());
    }

}