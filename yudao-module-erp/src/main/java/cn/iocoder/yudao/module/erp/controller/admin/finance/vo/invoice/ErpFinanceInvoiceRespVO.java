package cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Schema(description = "管理后台 - ERP 发票 Response VO")
@Data
public class ErpFinanceInvoiceRespVO {

    @Schema(description = "编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Long id;

    @Schema(description = "发票类型：1 销项 2 进项", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Integer invoiceType;

    @Schema(description = "发票号码", requiredMode = Schema.RequiredMode.REQUIRED, example = "INV20261202001")
    private String invoiceNo;

    @Schema(description = "发票代码", example = "044001900111")
    private String invoiceCode;

    @Schema(description = "开票日期", requiredMode = Schema.RequiredMode.REQUIRED)
    private LocalDate issueDate;

    @Schema(description = "业务类型：1 销售出库 2 采购入库", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Integer bizType;

    @Schema(description = "业务单据编号", example = "1024")
    private Long bizId;

    @Schema(description = "业务单据号", example = "XSCK20261201000001")
    private String bizNo;

    @Schema(description = "订单编号", example = "2048")
    private Long orderId;

    @Schema(description = "订单号", example = "XSDD20261201000001")
    private String orderNo;

    @Schema(description = "往来单位编号", example = "4096")
    private Long partyId;

    @Schema(description = "往来单位名称", example = "某某客户")
    private String partyName;

    @Schema(description = "不含税金额", example = "1000.00")
    private BigDecimal amountWithoutTax;

    @Schema(description = "税额", example = "130.00")
    private BigDecimal taxAmount;

    @Schema(description = "价税合计", example = "1130.00")
    private BigDecimal totalAmount;

    @Schema(description = "是否红字：0 蓝字 1 红字", example = "0")
    private Integer isRed;

    @Schema(description = "原蓝字发票编号", example = "1")
    private Long originalInvoiceId;

    @Schema(description = "退款单编号", example = "1")
    private Long refundId;

    @Schema(description = "退款单号", example = "TK20261201000001")
    private String refundNo;

    @Schema(description = "状态：0 正常 1 已作废", example = "0")
    private Integer status;

    @Schema(description = "发票附件")
    private String fileUrl;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

}
