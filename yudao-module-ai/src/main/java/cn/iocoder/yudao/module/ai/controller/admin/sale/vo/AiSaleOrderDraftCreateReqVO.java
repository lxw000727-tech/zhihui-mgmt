package cn.iocoder.yudao.module.ai.controller.admin.sale.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

@Data
@Schema(description = "AI 销售订单草稿创建 Request VO")
public class AiSaleOrderDraftCreateReqVO {

    @Schema(description = "自然语言原话", requiredMode = Schema.RequiredMode.REQUIRED,
            example = "给比亚迪下 10 个 P1，单价 100")
    @NotEmpty(message = "自然语言原话不能为空")
    private String content;

    @Schema(description = "来源会话编号", example = "86")
    private Long conversationId;
}