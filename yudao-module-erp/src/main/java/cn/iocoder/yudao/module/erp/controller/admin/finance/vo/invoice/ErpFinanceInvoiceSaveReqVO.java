package cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "管理后台 - ERP 蓝字发票登记 Request VO")
@Data
public class ErpFinanceInvoiceSaveReqVO {

    @Schema(description = "发票类型：1 销项 2 进项", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = "发票类型不能为空")
    private Integer invoiceType;

    @Schema(description = "发票号码", requiredMode = Schema.RequiredMode.REQUIRED, example = "INV20261202001")
    @NotEmpty(message = "发票号码不能为空")
    private String invoiceNo;

    @Schema(description = "发票代码", example = "044001900111")
    private String invoiceCode;

    @Schema(description = "开票日期", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "开票日期不能为空")
    private LocalDate issueDate;

    @Schema(description = "业务类型：1 销售出库 2 采购入库", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = "业务类型不能为空")
    private Integer bizType;

    @Schema(description = "业务单据编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    @NotNull(message = "业务单据编号不能为空")
    private Long bizId;

    @Schema(description = "往来单位编号（缺省时按业务单据带出）", example = "4096")
    private Long partyId;

    @Schema(description = "往来单位名称（缺省时按业务单据带出）", example = "某某客户")
    private String partyName;

    @Schema(description = "不含税金额", requiredMode = Schema.RequiredMode.REQUIRED, example = "1000.00")
    @NotNull(message = "不含税金额不能为空")
    private BigDecimal amountWithoutTax;

    @Schema(description = "税额", requiredMode = Schema.RequiredMode.REQUIRED, example = "130.00")
    @NotNull(message = "税额不能为空")
    private BigDecimal taxAmount;

    @Schema(description = "价税合计", requiredMode = Schema.RequiredMode.REQUIRED, example = "1130.00")
    @NotNull(message = "价税合计不能为空")
    private BigDecimal totalAmount;

    @Schema(description = "发票附件")
    private String fileUrl;

    @Schema(description = "备注")
    private String remark;

}
