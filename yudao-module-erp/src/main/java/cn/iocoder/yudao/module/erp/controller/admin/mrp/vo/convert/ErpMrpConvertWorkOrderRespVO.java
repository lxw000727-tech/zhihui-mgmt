package cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Schema(description = "管理后台 - MRP 工单建议转生产工单 Response VO")
@Data
public class ErpMrpConvertWorkOrderRespVO {

    @Schema(description = "生成的工单数量", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Integer createdCount;

    @Schema(description = "跳过的行数", example = "0")
    private Integer skippedCount;

    @Schema(description = "生成的工单号列表", example = "[\"WO20261202001\"]")
    private List<String> workOrderCodes;

    @Schema(description = "回填到建议上的正式单号", example = "WO20261202001")
    private String bizNo;

}
