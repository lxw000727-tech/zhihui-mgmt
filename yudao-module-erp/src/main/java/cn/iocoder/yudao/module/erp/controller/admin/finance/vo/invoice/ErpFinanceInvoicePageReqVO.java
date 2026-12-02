package cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.time.LocalDate;

@Schema(description = "管理后台 - ERP 发票分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ErpFinanceInvoicePageReqVO extends PageParam {

    @Schema(description = "发票类型：1 销项 2 进项", example = "1")
    private Integer invoiceType;

    @Schema(description = "发票号码", example = "INV20261202001")
    private String invoiceNo;

    @Schema(description = "业务类型：1 销售出库 2 采购入库", example = "1")
    private Integer bizType;

    @Schema(description = "业务单据编号", example = "1024")
    private Long bizId;

    @Schema(description = "业务单据号", example = "XSCK20261201000001")
    private String bizNo;

    @Schema(description = "往来方编号（销项=客户编号，进项=供应商编号；对应 party_id）", example = "6056")
    private Long counterpartyId;

    @Schema(description = "是否红字：0 蓝字 1 红字", example = "0")
    private Integer isRed;

    @Schema(description = "状态：0 正常 1 已作废", example = "0")
    private Integer status;

    @Schema(description = "开票日期")
    private LocalDate[] issueDate;

}
