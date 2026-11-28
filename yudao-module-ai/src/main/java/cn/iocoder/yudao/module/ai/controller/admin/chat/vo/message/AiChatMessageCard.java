package cn.iocoder.yudao.module.ai.controller.admin.chat.vo.message;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

/**
 * AI 聊天消息「交互卡片」
 *
 * 方案 A：在消息返回体中增加 card 字段，用于承载结构化交互（如：新增用户信息确认表单）。
 * 卡片本身即「草稿」，随 assistant 消息持久化到 ai_chat_message.card，用户确认后回写状态。
 */
@Schema(description = "管理后台 - AI 聊天消息交互卡片")
@Data
public class AiChatMessageCard {

    /** 卡片类型：新增用户信息确认表单 */
    public static final String TYPE_USER_CREATE_FORM = "USER_CREATE_FORM";

    /** 卡片状态 */
    public static final String STATUS_PENDING = "PENDING";     // 待用户确认
    public static final String STATUS_CONFIRMED = "CONFIRMED"; // 用户已确认并执行
    public static final String STATUS_CANCELED = "CANCELED";   // 用户已取消

    @Schema(description = "卡片类型", example = "USER_CREATE_FORM")
    private String cardType;

    @Schema(description = "卡片标题", example = "新增用户信息确认")
    private String title;

    @Schema(description = "卡片说明")
    private String description;

    @Schema(description = "卡片状态", example = "PENDING")
    private String status;

    @Schema(description = "表单字段列表")
    private List<Field> fields;

    @Schema(description = "卡片字段")
    @Data
    public static class Field {

        @Schema(description = "字段键")
        private String key;

        @Schema(description = "字段标签")
        private String label;

        @Schema(description = "字段值（回显）")
        private String value;

        @Schema(description = "字段类型：text / select / password")
        private String type;

        @Schema(description = "是否必填")
        private Boolean required;

        @Schema(description = "是否可编辑")
        private Boolean editable;

        @Schema(description = "下拉选项（type=select 时）")
        private List<Option> options;

        @Schema(description = "占位提示")
        private String placeholder;

        @Schema(description = "字段说明")
        private String tip;

    }

    @Schema(description = "下拉选项")
    @Data
    public static class Option {

        @Schema(description = "选项标签")
        private String label;

        @Schema(description = "选项值")
        private String value;

        public Option() {
        }

        public Option(String label, String value) {
            this.label = label;
            this.value = value;
        }

    }

}