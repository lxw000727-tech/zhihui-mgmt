package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * ERP 售后退款单 Response VO
 *
 * 继承 DO 全部字段，另拼客户名称
 *
 * @author 智慧管理平台
 */
@Schema(description = "管理后台 - ERP 售后退款单 Response VO")
@Data
public class ErpSaleRefundRespVO {

    @Schema(description = "编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    private Long id;

    @Schema(description = "退款单号", requiredMode = Schema.RequiredMode.REQUIRED, example = "TKD20261128001")
    private String no;

    @Schema(description = "销售退货单编号", example = "1024")
    private Integer refundType;
    private Long returnId;

    @Schema(description = "销售退货单号", example = "XSTH20261128001")
    private String returnNo;

    @Schema(description = "销售订单编号", example = "1024")
    private Long orderId;

    @Schema(description = "销售订单号", example = "XSDD20261128001")
    private String orderNo;

    @Schema(description = "客户编号", example = "1")
    private Long customerId;

    @Schema(description = "客户名称", example = "智慧管理平台客户")
    private String customerName;

    @Schema(description = "结算账户编号", example = "1")
    private Long accountId;

    @Schema(description = "退款金额，单位：元", example = "100.00")
    private BigDecimal refundPrice;

    @Schema(description = "退款状态：0待退款、1成功、2失败可重试、3取消", requiredMode = Schema.RequiredMode.REQUIRED, example = "0")
    private Integer status;

    @Schema(description = "失败原因", example = "应退上限不足")
    private String failReason;

    @Schema(description = "冲抵收款单编号", example = "2048")
    private Long receiptId;

    @Schema(description = "退款成功时间")
    private LocalDateTime refundTime;

    @Schema(description = "红冲标记：0无需红冲、1待红冲、2已红冲", example = "0")
    private Integer invoiceRedFlag;

    @Schema(description = "备注")
    private String reason;
    private Long afterSaleId;
    private String remark;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

}
