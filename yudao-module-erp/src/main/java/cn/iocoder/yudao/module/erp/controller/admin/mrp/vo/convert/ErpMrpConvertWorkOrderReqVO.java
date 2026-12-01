package cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - MRP 工单建议转生产工单 Request VO")
@Data
public class ErpMrpConvertWorkOrderReqVO {

    @Schema(description = "建议编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = "建议编号不能为空")
    private Long suggestionId;

    @Schema(description = "来源销售订单编号（必须在该建议的需求来源中，下推走 MES 既有桥接入口）",
            requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = "来源销售订单编号不能为空")
    private Long orderId;

}
