package cn.iocoder.yudao.module.ai.controller.admin.chat.vo.conversation;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "管理后台 - 默认聊天角色 Response VO（L211）")
@Data
public class AiChatConversationDefaultRoleRespVO {

    @Schema(description = "角色编号", example = "1")
    private Long roleId;

    @Schema(description = "角色名称", example = "小普智询")
    private String roleName;

}