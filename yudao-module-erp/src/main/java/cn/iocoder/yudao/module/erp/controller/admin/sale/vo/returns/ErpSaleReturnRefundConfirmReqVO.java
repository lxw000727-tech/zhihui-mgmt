package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * ERP 销售退货 - 人工确认退款完成 Request VO（拓普定制 L75）
 */
@Schema(description = "管理后台 - ERP 销售退货人工确认退款完成 Request VO（拓普定制）")
@Data
public class ErpSaleReturnRefundConfirmReqVO {

    @Schema(description = "退货单编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "15026")
    @NotNull(message = "退货单编号不能为空")
    private Long id;

    @Schema(description = "确认备注（可选，≤200 字）", example = "质量折让，剩余差额不再追退")
    @Size(max = 200, message = "确认备注不能超过 200 字")
    private String remark;

}
