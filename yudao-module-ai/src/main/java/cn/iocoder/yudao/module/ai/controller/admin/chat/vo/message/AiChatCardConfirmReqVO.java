package cn.iocoder.yudao.module.ai.controller.admin.chat.vo.message;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.Map;

@Schema(description = "管理后台 - 聊天卡片确认 Request VO")
@Data
public class AiChatCardConfirmReqVO {

    @Schema(description = "卡片所属的 assistant 消息编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    @NotNull(message = "消息编号不能为空")
    private Long messageId;

    @Schema(description = "用户编辑后的表单字段（key -> value）")
    private Map<String, String> fieldValues;

}