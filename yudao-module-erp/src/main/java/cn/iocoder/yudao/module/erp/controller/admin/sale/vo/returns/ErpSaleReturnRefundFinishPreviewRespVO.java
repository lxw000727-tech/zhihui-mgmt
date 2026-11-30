package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/**
 * ERP 销售退货 - 退款收口预览 Response VO（拓普定制 L75：人工确认退款完成）
 *
 * 口径：保留累计口径；部分退款（质量折让等）累计达不到应退上限时 refund_finished 永不置 1，售后关不掉，
 * 由本接口给出当前口径并供人工确认收口。
 */
@Schema(description = "管理后台 - ERP 销售退货退款收口预览 Response VO（拓普定制）")
@Data
public class ErpSaleReturnRefundFinishPreviewRespVO {

    @Schema(description = "退货单编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "15026")
    private Long id;

    @Schema(description = "退货单号", example = "XSTH20261130000002")
    private String no;

    @Schema(description = "已退款金额（退货单 refundPrice，含手工收款聚合），单位：元", example = "620.00")
    private BigDecimal refundedPrice;

    @Schema(description = "应退上限（与退款单校验同一口径 calculateCapAmount），单位：元", example = "700.60")
    private BigDecimal capAmount;

    @Schema(description = "剩余应退（应退上限 − 已退款，下限 0），单位：元", example = "80.60")
    private BigDecimal remainingAmount;

    @Schema(description = "是否可人工确认退款完成", requiredMode = Schema.RequiredMode.REQUIRED, example = "true")
    private Boolean canConfirm;

    @Schema(description = "不可确认时的原因（可确认时为 null）", example = "货物收退环节未完成")
    private String blockReason;

}
