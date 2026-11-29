package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment;

import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentItemDO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * ERP 销售发运单 Response VO（拓普定制）
 *
 * @author 拓普定制
 */
@Schema(description = "管理后台 - ERP 销售发运单 Response VO")
@Data
public class ErpSaleShipmentRespVO {

    @Schema(description = "编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Long id;

    @Schema(description = "发运单号", requiredMode = Schema.RequiredMode.REQUIRED, example = "FY20261129001")
    private String no;

    @Schema(description = "销售出库单编号", example = "15587")
    private Long outId;

    @Schema(description = "出库单号快照", example = "XSCK20260001")
    private String outNo;

    @Schema(description = "销售订单编号", example = "15009")
    private Long orderId;

    @Schema(description = "销售订单号快照", example = "XSDD20260009")
    private String orderNo;

    @Schema(description = "所属出库单批次快照", example = "1")
    private Integer batchNo;

    @Schema(description = "发货通知单编码快照", example = "TZFH20261129001")
    private String noticeCode;

    @Schema(description = "客户编号", example = "1")
    private Long customerId;

    @Schema(description = "客户名称", example = "特斯拉（上海）超级工厂")
    private String customerName;

    @Schema(description = "配送方式：1厂家配送自有车/2第三方物流托运/3送中转仓VMI/4客户自提", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Integer deliveryMethod;

    @Schema(description = "承运商", example = "顺丰速运")
    private String carrierName;

    @Schema(description = "承运商编号（预留）", example = "1")
    private Long carrierId;

    @Schema(description = "车牌", example = "浙A12345")
    private String vehiclePlate;

    @Schema(description = "司机姓名", example = "张三")
    private String driverName;

    @Schema(description = "司机电话", example = "13800000000")
    private String driverPhone;

    @Schema(description = "运单号", example = "SF123456789")
    private String waybillNo;

    @Schema(description = "提货人", example = "李四")
    private String pickupPerson;

    @Schema(description = "提货人电话", example = "13900000000")
    private String pickupPhone;

    @Schema(description = "中转仓编号", example = "8002")
    private Long destWarehouseId;

    @Schema(description = "中转仓名称", example = "成品库（平湖一厂）")
    private String destWarehouseName;

    @Schema(description = "收货人快照", example = "王五")
    private String consigneeName;

    @Schema(description = "收货人电话快照", example = "13700000000")
    private String consigneeTelephone;

    @Schema(description = "收货地址快照", example = "浙江省嘉兴市XX路1号")
    private String consigneeAddress;

    @Schema(description = "发运总数量", example = "10.00")
    private BigDecimal totalCount;

    @Schema(description = "装车时间")
    private LocalDateTime loadTime;

    @Schema(description = "发运时间")
    private LocalDateTime shipTime;

    @Schema(description = "签收时间")
    private LocalDateTime signTime;

    @Schema(description = "签收人", example = "王五")
    private String signPerson;

    @Schema(description = "签收结果：0未签收/1全部签收/2部分签收/3拒收", example = "0")
    private Integer signResult;

    @Schema(description = "发运状态：0待装车/1已装车待发运/2在途/3已完成/4已取消", requiredMode = Schema.RequiredMode.REQUIRED, example = "0")
    private Integer status;

    @Schema(description = "运费金额（仅登记）", example = "500.00")
    private BigDecimal freightAmount;

    @Schema(description = "运费承担方：1厂家承担/2厂家代垫客户承担/3客户到付", example = "1")
    private Integer freightBearType;

    @Schema(description = "运费付款单号（预留）", example = "YFKD20261129001")
    private String freightPaymentNo;

    @Schema(description = "运费收款单号（预留）", example = "YSKD20261129001")
    private String freightReceiptNo;

    @Schema(description = "拒收退货单号（人工回填，仅追溯）", example = "XSTH20261129000001")
    private String returnNo;

    @Schema(description = "附件地址")
    private String fileUrl;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "当前运输节点：0待发运/1已装车/2已发运运输中/3已到达/4已签收/5部分签收/6拒收", example = "2")
    private Integer currentNode;

    @Schema(description = "当前运输节点时间")
    private LocalDateTime currentNodeTime;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "发运明细列表")
    private List<ErpSaleShipmentItemDO> items;

}
