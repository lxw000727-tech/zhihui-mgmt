package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Schema(description = "管理后台 - ERP 售后退款单分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ErpSaleRefundPageReqVO extends PageParam {

    @Schema(description = "退款单号，模糊匹配", example = "TKD20261128001")
    private String no;

    @Schema(description = "销售退货单号，模糊匹配", example = "XSTH20261128001")
    private String returnNo;

    @Schema(description = "客户编号", example = "1")
    private Long customerId;

    @Schema(description = "退款状态：0待退款、1成功、2失败可重试、3取消", example = "0")
    private Integer status;
    private Integer refundType;

    @Schema(description = "红冲标记：0无需红冲、1待红冲、2已红冲", example = "0")
    private Integer invoiceRedFlag;

}
