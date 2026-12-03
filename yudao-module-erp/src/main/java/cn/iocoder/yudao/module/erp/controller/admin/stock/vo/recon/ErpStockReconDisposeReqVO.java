package cn.iocoder.yudao.module.erp.controller.admin.stock.vo.recon;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
@Schema(description = "ERP 库存对账差异处置 Request VO")
public class ErpStockReconDisposeReqVO {

    @Schema(description = "差异记录编号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "差异记录编号不能为空")
    private Long id;

    @Schema(description = "处置状态：1 已确认 / 2 已忽略", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "处置状态不能为空")
    private Integer status;

    @Schema(description = "处置备注")
    private String remark;
}
