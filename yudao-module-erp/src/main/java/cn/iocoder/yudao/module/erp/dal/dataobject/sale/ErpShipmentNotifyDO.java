package cn.iocoder.yudao.module.erp.dal.dataobject.sale;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.time.LocalDateTime;

/**
 * 发运通知 DO（站内通知）。
 *
 * <p>由 MQ 消费端写入：发运单装车/发运/签收时，生产端把事件投进 outbox，
 * 消费端按「订单创建人 + 发运岗」逐个接收人落一行。
 *
 * <p>幂等由唯一键 {@code (event_key, receiver_id)} 保证：同一事件重复投递不会重复通知。
 *
 * @author 智慧管理平台
 */
@TableName("erp_shipment_notify")
@KeySequence("erp_shipment_notify_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ErpShipmentNotifyDO extends BaseDO {

    /** 已装车 */
    public static final String NODE_LOADED = "LOADED";
    /** 已发运（在途） */
    public static final String NODE_SHIPPED = "SHIPPED";
    /** 已签收（含全部签收/部分签收/全部拒收） */
    public static final String NODE_SIGNED = "SIGNED";

    @TableId
    private Long id;

    private Long shipmentId;

    private String shipmentNo;

    private Long orderId;

    private String orderNo;

    /**
     * 节点类型，见 {@link #NODE_LOADED} / {@link #NODE_SHIPPED} / {@link #NODE_SIGNED}
     */
    private String nodeType;

    private LocalDateTime nodeTime;

    private String title;

    private String content;

    /**
     * 接收人：system_users.id
     */
    private Long receiverId;

    private Boolean readStatus;

    private LocalDateTime readTime;

    /**
     * 事件幂等键，与 mq_outbox.event_key 同源，形如 {@code shipment:12:SHIPPED:345}
     */
    private String eventKey;

}