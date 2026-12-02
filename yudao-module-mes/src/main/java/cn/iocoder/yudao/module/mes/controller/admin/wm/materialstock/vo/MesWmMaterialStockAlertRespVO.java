package cn.iocoder.yudao.module.mes.controller.admin.wm.materialstock.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "管理后台 - MES 库存安全库存预警 Response VO")
@Data
public class MesWmMaterialStockAlertRespVO {

    @Schema(description = "低于安全库存的物料数量", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    private Integer total;

    @Schema(description = "低于安全库存的物料清单", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<Item> items;

    @Data
    public static class Item {

        @Schema(description = "物料编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "3020")
        private Long itemId;

        @Schema(description = "物料编码", requiredMode = Schema.RequiredMode.REQUIRED, example = "M-R-005")
        private String itemCode;

        @Schema(description = "物料名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "包装膜 PE")
        private String itemName;

        @Schema(description = "现存量", requiredMode = Schema.RequiredMode.REQUIRED, example = "0")
        private BigDecimal stockQuantity;

        @Schema(description = "安全库存", requiredMode = Schema.RequiredMode.REQUIRED, example = "100")
        private BigDecimal safetyStock;

        @Schema(description = "缺口（安全库存-现存量）", requiredMode = Schema.RequiredMode.REQUIRED, example = "100")
        private BigDecimal shortage;

    }

}