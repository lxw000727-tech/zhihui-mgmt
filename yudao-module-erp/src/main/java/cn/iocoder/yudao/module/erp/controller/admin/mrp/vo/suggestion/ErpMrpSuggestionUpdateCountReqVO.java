package cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.suggestion;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

@Schema(description = "管理后台 - ERP MRP 建议量修改 Request VO")
@Data
public class ErpMrpSuggestionUpdateCountReqVO {

    @Schema(description = "编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = "编号不能为空")
    private Long id;

    @Schema(description = "建议量", requiredMode = Schema.RequiredMode.REQUIRED, example = "7.00")
    @NotNull(message = "建议量不能为空")
    @DecimalMin(value = "0", inclusive = false, message = "建议量必须大于 0")
    private BigDecimal suggestCount;

}
