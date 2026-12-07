package cn.iocoder.yudao.module.erp.dal.dataobject.sale;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.time.LocalDateTime;

/**
 * ERP 销售发运单 DO（平台定制，规格书第⑨项）
 *
 * 三单分工：发货通知单管仓内指令、销售出库单管库存与应收、发运单管运输与签收；
 * 发运单不记库存账、不记应收账
 *
 * @author 智慧管理平台
 */
@TableName(value = "erp_sale_shipment")
@KeySequence("erp_sale_shipment_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpSaleShipmentDO extends BaseDO {

    /**
     * 发运状态 - 待装车
     */
    public static final int STATUS_WAIT_LOAD = 0;
    /**
     * 发运状态 - 已装车待发运
     */
    public static final int STATUS_LOADED = 1;
    /**
     * 发运状态 - 在途
     */
    public static final int STATUS_TRANSIT = 2;
    /**
     * 发运状态 - 已完成
     */
    public static final int STATUS_FINISHED = 3;
    /**
     * 发运状态 - 已取消
     */
    public static final int STATUS_CANCELED = 4;

    /**
     * 签收结果 - 未签收
     */
    public static final int SIGN_RESULT_NONE = 0;
    /**
     * 签收结果 - 全部签收
     */
    public static final int SIGN_RESULT_ALL_SIGNED = 1;
    /**
     * 签收结果 - 部分签收
     */
    public static final int SIGN_RESULT_PART_SIGNED = 2;
    /**
     * 签收结果 - 拒收
     */
    public static final int SIGN_RESULT_REJECTED = 3;

    /**
     * 编号
     */
    @TableId
    private Long id;
    /**
     * 发运单号（服务端生成，前缀 FY）
     */
    private String no;
    /**
     * 销售出库单编号
     *
     * 关联 {@link ErpSaleOutDO#getId()}
     */
    private Long outId;
    /**
     * 出库单号快照
     */
    private String outNo;
    /**
     * 销售订单编号
     */
    private Long orderId;
    /**
     * 销售订单号快照
     */
    private String orderNo;
    /**
     * 所属出库单批次快照
     */
    private Integer batchNo;
    /**
     * 发货通知单编码快照（只存编码不建外键）
     */
    private String noticeCode;
    /**
     * 客户编号
     */
    private Long customerId;
    /**
     * 配送方式：1厂家配送自有车/2第三方物流托运/3送中转仓VMI/4客户自提
     */
    private Integer deliveryMethod;
    /**
     * 承运商（方式2必填；方式1可填自有车队名）
     */
    private String carrierName;
    /**
     * 承运商编号（预留）
     */
    private Long carrierId;
    /**
     * 车牌（方式1必填，方式4为提货车牌）
     */
    private String vehiclePlate;
    /**
     * 司机姓名（方式1必填）
     */
    private String driverName;
    /**
     * 司机电话（方式1必填）
     */
    private String driverPhone;
    /**
     * 运单号（方式2用，允许发运时为空事后补录）
     */
    private String waybillNo;
    /**
     * 提货人（方式4必填）
     */
    private String pickupPerson;
    /**
     * 提货人电话（方式4必填，身份证号不落库）
     */
    private String pickupPhone;
    /**
     * 中转仓编号（方式3必填，关联 erp_warehouse.id）
     */
    private Long destWarehouseId;
    /**
     * 收货人快照（默认带入发货通知单 recipientName，落库后不随源变更）
     */
    private String consigneeName;
    /**
     * 收货人电话快照
     */
    private String consigneeTelephone;
    /**
     * 收货地址快照
     */
    private String consigneeAddress;
    /**
     * 发运总数量（服务端按明细汇总）
     */
    private java.math.BigDecimal totalCount;
    /**
     * 装车时间
     */
    private LocalDateTime loadTime;
    /**
     * 发运时间
     */
    private LocalDateTime shipTime;
    /**
     * 签收时间
     */
    private LocalDateTime signTime;
    /**
     * 签收人
     */
    private String signPerson;
    /**
     * 签收结果：0未签收/1全部签收/2部分签收/3拒收
     */
    private Integer signResult;
    /**
     * 发运状态：0待装车/1已装车待发运/2在途/3已完成/4已取消（自提单不经历2）
     */
    private Integer status;
    /**
     * 运费金额（仅登记）
     */
    private java.math.BigDecimal freightAmount;
    /**
     * 运费承担方：1厂家承担/2厂家代垫客户承担/3客户到付
     */
    private Integer freightBearType;
    /**
     * 运费付款单号（仅预留登记，本期不自动生成付款单）
     */
    private String freightPaymentNo;
    /**
     * 运费收款单号（仅预留登记，本期不自动生成收款单）
     */
    private String freightReceiptNo;
    /**
     * 拒收后人工回填的退货单号（仅追溯，发运单不自动生成退货单）
     */
    private String returnNo;
    /**
     * 附件地址
     */
    private String fileUrl;
    /**
     * 备注
     */
    private String remark;
    /**
     * 当前运输节点，只进不退：0待发运/1已装车/2已发运运输中/3已到达为里程碑，登记后即回写；
     * 4已签收、5部分签收、6拒收为签收完成的终态（对应 sign_result=1/2/3），完成时回写；
     * 未完成的过程登记（5/6）只进时间线，不回写
     */
    private Integer currentNode;
    /**
     * 当前运输节点时间
     */
    private LocalDateTime currentNodeTime;

}
