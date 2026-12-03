package cn.iocoder.yudao.module.ai.controller.admin.sale.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
@Schema(description = "AI 销售订单草稿提交 Request VO（字段为空则沿用 AI 草稿值）")
public class AiSaleOrderDraftSubmitReqVO {

    @Schema(description = "草稿编号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "草稿编号不能为空")
    private Long id;

    @Schema(description = "人工修改后的客户编号")
    private Long customerId;
    @Schema(description = "人工修改后的客户名称（customerId 为空时按名称匹配）")
    private String customerName;
    @Schema(description = "人工修改后的备注")
    private String remark;
    @Schema(description = "人工修改后的产品行（为空沿用 AI 草稿）")
    private List<Item> items;

    @Data
    @Schema(description = "人工修改后的产品行")
    public static class Item {
        private Long productId;
        private String productName;
        private Long productUnitId;
        private BigDecimal count;
        private BigDecimal price;
    }
}