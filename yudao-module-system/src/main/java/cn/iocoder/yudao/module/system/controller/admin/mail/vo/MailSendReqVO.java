package cn.iocoder.yudao.module.system.controller.admin.mail.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Schema(description = "管理后台 - 内部邮件发送/存草稿 Request VO（拓普定制）")
@Data
public class MailSendReqVO {

    @Schema(description = "邮件编号（存草稿后再发送时传）", example = "1")
    private Long id;

    @Schema(description = "类型:1邮件 2公告 3文档 4报表", example = "1")
    @NotNull(message = "邮件类型不能为空")
    private Integer type;

    @Schema(description = "主题", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = "主题不能为空")
    private String subject;

    @Schema(description = "富文本正文")
    private String content;

    @Schema(description = "附件 URL 列表")
    private List<String> attachments;

    @Schema(description = "指定收件人用户编号列表")
    private List<Long> userIds;

    @Schema(description = "指定收件部门编号列表（含下级）")
    private List<Long> deptIds;

    @Schema(description = "是否发送给全部可登录管理人员", example = "false")
    private Boolean sendAll;

}
