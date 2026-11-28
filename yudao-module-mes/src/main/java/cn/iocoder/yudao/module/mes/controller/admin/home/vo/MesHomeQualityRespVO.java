package cn.iocoder.yudao.module.mes.controller.admin.home.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/**
 * MES 首页 - 质量检验汇总 Response VO
 */
@Schema(description = "管理后台 - MES 首页质量检验汇总 Response VO")
@Data
public class MesHomeQualityRespVO {

    @Schema(description = "检验类型名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "来料检验IQC")
    private String typeName;

    @Schema(description = "检验数量", requiredMode = Schema.RequiredMode.REQUIRED, example = "1200")
    private BigDecimal checkQuantity;

    @Schema(description = "合格数量", requiredMode = Schema.RequiredMode.REQUIRED, example = "1180")
    private BigDecimal qualifiedQuantity;

    @Schema(description = "合格率(%)", requiredMode = Schema.RequiredMode.REQUIRED, example = "98.3")
    private BigDecimal passRate;

}
