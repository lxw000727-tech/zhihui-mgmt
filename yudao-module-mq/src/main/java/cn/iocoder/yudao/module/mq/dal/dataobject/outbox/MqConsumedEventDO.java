package cn.iocoder.yudao.module.mq.dal.dataobject.outbox;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

/**
 * 消费幂等台账 DO：同一 (event_key, consumer_group) 只会被成功消费一次。
 *
 * <p>用法：消费端在同一事务里先 {@code insert}（唯一键冲突 = 已处理过，直接 ack），
 * 业务成功后把 status 置 DONE。业务失败回滚，占位一并回滚，重投可正常再来一次。
 *
 * @author 拓普 ERP
 */
@TableName("mq_consumed_event")
@KeySequence("mq_consumed_event_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class MqConsumedEventDO extends TenantBaseDO {

    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_DONE = "DONE";

    @TableId
    private Long id;

    private String eventKey;

    private String consumerGroup;

    private String status;

    /** 处理结果摘要，如 NOTIFIED / SKIPPED / APPLIED */
    private String result;

}