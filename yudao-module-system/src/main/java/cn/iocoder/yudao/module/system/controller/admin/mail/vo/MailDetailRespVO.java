package cn.iocoder.yudao.module.system.controller.admin.mail.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "管理后台 - 内部邮件详情 Response VO（平台定制）")
@Data
public class MailDetailRespVO {

    @Schema(description = "邮件编号", example = "1")
    private Long id;
    @Schema(description = "类型:1邮件 2公告 3文档 4报表", example = "1")
    private Integer type;
    @Schema(description = "主题")
    private String subject;
    @Schema(description = "富文本正文")
    private String content;
    @Schema(description = "附件 URL 列表")
    private List<String> attachments;
    @Schema(description = "发件人姓名")
    private String senderName;
    @Schema(description = "发送时间")
    private LocalDateTime sendTime;

    @Schema(description = "当前用户是否已读")
    private Boolean readFlag;

    @Schema(description = "收件总人数（仅发件人可见）", example = "12")
    private Integer totalRecipients;
    @Schema(description = "已读人数（仅发件人可见）", example = "8")
    private Integer readCount;

    @Schema(description = "已读回执明细（仅发件人可见）")
    private List<RecipientStat> receiptList;

    @Schema(description = "已读回执行")
    @Data
    public static class RecipientStat {
        @Schema(description = "收件人姓名")
        private String name;
        @Schema(description = "是否已读")
        private Boolean readFlag;
        @Schema(description = "阅读时间")
        private LocalDateTime readTime;
    }

}
