package cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "管理后台 - ERP MRP 运算 Response VO")
@Data
public class ErpMrpGenerateRespVO {

    @Schema(description = "运算批次编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Long runId;

    @Schema(description = "运算单号", requiredMode = Schema.RequiredMode.REQUIRED, example = "MRP20261202000001")
    private String no;

    @Schema(description = "建议总数", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    private Integer suggestionCount;

    @Schema(description = "请购建议数", requiredMode = Schema.RequiredMode.REQUIRED, example = "3")
    private Integer purchaseCount;

    @Schema(description = "工单建议数", requiredMode = Schema.RequiredMode.REQUIRED, example = "2")
    private Integer workOrderCount;

}
