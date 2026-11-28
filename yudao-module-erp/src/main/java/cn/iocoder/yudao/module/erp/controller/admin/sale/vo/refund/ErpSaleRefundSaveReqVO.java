package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

@Schema(description = "管理后台 - ERP 售后退款单创建/修改 Request VO")
@Data
public class ErpSaleRefundSaveReqVO {

    @Schema(description = "编号（修改时必传，本期仅创建）", example = "1024")
    private Long id;

    @Schema(description = "销售退货单编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    @NotNull(message = "销售退货单编号不能为空")
    private Long returnId;

    @Schema(description = "退款金额，单位：元（正数）", requiredMode = Schema.RequiredMode.REQUIRED, example = "100.00")
    @NotNull(message = "退款金额不能为空")
    @DecimalMin(value = "0.01", message = "退款金额必须大于 0")
    private BigDecimal refundPrice;

    @Schema(description = "结算账户编号（退款账户）", example = "1")
    private Long accountId;

    @Schema(description = "备注", example = "半年内质量问题退款")
    private String remark;

}
