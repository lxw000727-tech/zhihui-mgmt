package cn.iocoder.yudao.module.mq.dal.dataobject.outbox;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 事务性发件箱 DO。
 *
 * <p>业务事务内 insert 一行，独立投递器把它投到 MQ 并回写状态。
 * <b>不要</b>在业务代码里直接改 status：状态迁移只由投递器持有（PENDING → SENDING → SENT/DEAD）。
 *
 * <p>继承 {@link TenantBaseDO} 是刻意的：写入时由租户拦截器自动补 tenant_id，
 * 投递器用 {@code TenantUtils.executeIgnore} 跨租户扫描，消费端再按行内 tenant_id 还原上下文。
 *
 * @author 拓普 ERP
 */
@TableName(value = "mq_outbox", autoResultMap = true)
@KeySequence("mq_outbox_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class MqOutboxDO extends TenantBaseDO {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_SENDING = "SENDING";
    public static final String STATUS_SENT = "SENT";
    public static final String STATUS_DEAD = "DEAD";

    /** 投递器写 updater 的固定值，便于审计区分「人改」与「机器改」 */
    public static final String UPDATER_RELAYER = "mq-outbox-relay";

    @TableId
    private Long id;

    /**
     * 业务类型，如 shipment.status.changed
     */
    private String bizType;
    /**
     * 业务主键（字符串化，兼容 bigint / 复合键）
     */
    private String bizId;
    /**
     * 事件幂等键：同一个业务事件重复调用 {@code append} 只会入表一次
     */
    private String eventKey;

    private String exchangeName;

    private String routingKey;

    /**
     * 业务负载；投递时原样塞进 {@code MqEventEnvelope#payload}
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> payload;

    private String status;

    private Integer retryCount;

    private LocalDateTime nextRetryTime;

    /**
     * 最近一次失败原因，截断到 512 字符（含异常类名，不含堆栈）
     */
    private String lastError;

    private LocalDateTime sentTime;

    private String traceId;

    /**
     * 冗余自 {@link BaseDO} 语义：creator 记录发起写库的登录用户，便于追「谁触发了这条事件」
     */
    public boolean isTerminal() {
        return STATUS_SENT.equals(status) || STATUS_DEAD.equals(status);
    }

}