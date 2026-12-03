package cn.iocoder.yudao.module.ai.controller.admin.sale.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * AI 销售订单草稿内容（解析并匹配主数据后的快照）。
 */
@Data
@Schema(description = "AI 销售订单草稿内容")
public class AiSaleOrderDraftContent {

    @Schema(description = "客户编号")
    private Long customerId;
    @Schema(description = "客户名称")
    private String customerName;
    @Schema(description = "备注")
    private String remark;
    @Schema(description = "产品行")
    private List<Item> items = new ArrayList<>();

    @Data
    @Schema(description = "产品行")
    public static class Item {
        @Schema(description = "产品编号")
        private Long productId;
        @Schema(description = "产品名称")
        private String productName;
        @Schema(description = "产品单位编号")
        private Long productUnitId;
        @Schema(description = "数量")
        private BigDecimal count;
        @Schema(description = "单价")
        private BigDecimal price;
    }
}