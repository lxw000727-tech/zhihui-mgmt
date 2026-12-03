package cn.iocoder.yudao.module.ai.controller.admin.sale.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "AI 销售订单草稿 Response VO")
public class AiSaleOrderDraftRespVO {

    @Schema(description = "草稿编号")
    private Long id;
    @Schema(description = "原始自然语言")
    private String sourceText;
    @Schema(description = "AI 是否起草")
    private Integer aiDraftFlag;
    @Schema(description = "状态：0 草稿 / 1 已提交 / 2 提交中")
    private Integer status;
    @Schema(description = "提交后正式单编号")
    private Long submittedOrderId;
    @Schema(description = "草稿内容")
    private AiSaleOrderDraftContent content;

    @Schema(description = "提交结果")
    @Data
    public static class SubmitResult {
        private Long draftId;
        private Long orderId;
        private String orderNo;
        private Boolean duplicated;
    }
}