package cn.iocoder.yudao.module.system.dal.dataobject.mail;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 内部邮件主表 DO（拓普定制：邮件中心）
 */
@TableName("system_mail_main")
@KeySequence("system_mail_main_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class MailMainDO extends TenantBaseDO {

    @TableId
    private Long id;
    /** 类型:1邮件 2公告 3文档 4报表 */
    private Integer type;
    private String subject;
    /** 富文本正文 */
    private String content;
    /** 附件 URL，逗号分隔 */
    private String attachments;
    private Long senderId;
    private Long senderDeptId;
    private LocalDateTime sendTime;
    /** 状态:0草稿 1已发送 */
    private Integer status;
    /** 草稿收件范围快照 JSON（draft 用） */
    private String scopeJson;

}
