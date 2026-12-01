package cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - ERP 原始订单作废 Request VO")
@Data
public class ErpRawOrderVoidReqVO {

    @Schema(description = "原始主单编号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "原始主单编号不能为空")
    private Long id;

    @Schema(description = "作废原因（必填，留痕）", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = "作废原因不能为空")
    private String reason;

}