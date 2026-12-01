package cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - MRP 请购建议转采购订单 Request VO")
@Data
public class ErpMrpConvertPurchaseReqVO {

    @Schema(description = "建议编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = "建议编号不能为空")
    private Long suggestionId;

    @Schema(description = "供应商编号（采购订单必填，由调用方指定，不做默认）",
            requiredMode = Schema.RequiredMode.REQUIRED, example = "2048")
    @NotNull(message = "供应商编号不能为空")
    private Long supplierId;

    @Schema(description = "结算账户编号", example = "1024")
    private Long accountId;

    @Schema(description = "备注", example = "MRP 请购建议转单")
    private String remark;

}
