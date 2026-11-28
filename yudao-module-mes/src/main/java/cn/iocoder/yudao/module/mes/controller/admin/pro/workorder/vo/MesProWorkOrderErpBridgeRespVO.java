package cn.iocoder.yudao.module.mes.controller.admin.pro.workorder.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Schema(description = "管理后台 - ERP 销售订单生成生产工单结果 Response VO")
@Data
public class MesProWorkOrderErpBridgeRespVO {

    @Schema(description = "生成的工单数量", requiredMode = Schema.RequiredMode.REQUIRED, example = "3")
    private Integer createdCount;

    @Schema(description = "跳过的行数（该产品已生成过工单）", example = "1")
    private Integer skippedCount;

    @Schema(description = "生成的工单编码列表", example = "[\"WO20261128001\"]")
    private List<String> workOrderCodes;

    @Schema(description = "未配置产品 BOM 的产品列表（对应生成的工单 BOM 为空，需在 MES 产品 BOM 补录）",
            example = "[\"[CP-001] 成品A\"]")
    private List<String> noBomProducts;

}
