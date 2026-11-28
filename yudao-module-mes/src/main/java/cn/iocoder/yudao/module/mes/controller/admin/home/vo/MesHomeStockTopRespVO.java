package cn.iocoder.yudao.module.mes.controller.admin.home.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/**
 * MES 首页 - 库存数量 Top Response VO
 */
@Schema(description = "管理后台 - MES 首页库存数量 Top Response VO")
@Data
public class MesHomeStockTopRespVO {

    @Schema(description = "物料编码", requiredMode = Schema.RequiredMode.REQUIRED, example = "RM-001")
    private String itemCode;

    @Schema(description = "物料名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "黑色母粒")
    private String itemName;

    @Schema(description = "库存数量", requiredMode = Schema.RequiredMode.REQUIRED, example = "143600")
    private BigDecimal quantity;

}
