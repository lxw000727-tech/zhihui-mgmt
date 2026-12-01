package cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "管理后台 - ERP 红字发票登记 Request VO")
@Data
public class ErpFinanceInvoiceRedReqVO {

    @Schema(description = "发票号码", requiredMode = Schema.RequiredMode.REQUIRED, example = "INV20261202002R")
    @NotEmpty(message = "发票号码不能为空")
    private String invoiceNo;

    @Schema(description = "发票代码", example = "044001900111")
    private String invoiceCode;

    @Schema(description = "开票日期", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "开票日期不能为空")
    private LocalDate issueDate;

    @Schema(description = "原蓝字发票编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = "原蓝字发票编号不能为空")
    private Long originalInvoiceId;

    @Schema(description = "退款单编号（须为退款成功状态）", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = "退款单编号不能为空")
    private Long refundId;

    @Schema(description = "不含税金额（正数，落库按负数记账）", requiredMode = Schema.RequiredMode.REQUIRED, example = "1000.00")
    @NotNull(message = "不含税金额不能为空")
    private BigDecimal amountWithoutTax;

    @Schema(description = "税额（正数，落库按负数记账）", requiredMode = Schema.RequiredMode.REQUIRED, example = "130.00")
    @NotNull(message = "税额不能为空")
    private BigDecimal taxAmount;

    @Schema(description = "价税合计（正数，落库按负数记账）", requiredMode = Schema.RequiredMode.REQUIRED, example = "1130.00")
    @NotNull(message = "价税合计不能为空")
    private BigDecimal totalAmount;

    @Schema(description = "发票附件")
    private String fileUrl;

    @Schema(description = "备注")
    private String remark;

}
