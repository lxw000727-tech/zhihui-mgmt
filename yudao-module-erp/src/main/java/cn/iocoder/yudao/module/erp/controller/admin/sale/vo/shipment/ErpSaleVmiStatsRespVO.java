package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/**
 * ERP 寄售（VMI）统计 Response VO（拓普定制，规格书 9.x VMI）
 *
 * 只读聚合统计，严禁走调拨单或 MES transfer 记账
 *
 * @author 拓普定制
 */
@Schema(description = "管理后台 - 寄售（VMI）统计 Response VO")
@Data
public class ErpSaleVmiStatsRespVO {

    @Schema(description = "产品编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "7038")
    private Long productId;

    @Schema(description = "产品名称", example = "无纺布复合膜")
    private String productName;

    @Schema(description = "中转仓编号", example = "8002")
    private Long destWarehouseId;

    @Schema(description = "中转仓名称", example = "成品库（平湖一厂）")
    private String destWarehouseName;

    @Schema(description = "寄售在途数量 = 方式3 在途发运明细 Σ(count - signed - rejected)", example = "10.00")
    private BigDecimal consignmentTransitCount;

    @Schema(description = "寄售库存数量 = 方式3 已签收(完成)发运明细 Σ(signed_count)", example = "6.00")
    private BigDecimal consignmentStockCount;

}
