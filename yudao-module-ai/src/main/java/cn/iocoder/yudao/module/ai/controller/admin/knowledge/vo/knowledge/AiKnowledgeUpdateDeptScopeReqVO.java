package cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.knowledge;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Schema(description = "管理后台 - 知识库部门范围变更 Request VO（ISSUE-108）")
@Data
public class AiKnowledgeUpdateDeptScopeReqVO {

    @Schema(description = "知识库编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "3")
    @NotNull(message = "知识库编号不能为空")
    private Long id;

    @Schema(description = "部门范围模式：ALL / CUSTOM", requiredMode = Schema.RequiredMode.REQUIRED, example = "CUSTOM")
    @NotBlank(message = "部门范围模式不能为空")
    private String mode;

    @Schema(description = "部门编号列表（mode=CUSTOM 时必填）", example = "[100,101]")
    private List<Long> deptIds;

}