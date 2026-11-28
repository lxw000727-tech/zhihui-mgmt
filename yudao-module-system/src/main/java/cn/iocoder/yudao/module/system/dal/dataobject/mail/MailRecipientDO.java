package cn.iocoder.yudao.module.system.dal.dataobject.mail;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 内部邮件收件表 DO：一人一行，已读互不影响（拓普定制）
 */
@TableName("system_mail_recipient")
@KeySequence("system_mail_recipient_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class MailRecipientDO extends TenantBaseDO {

    @TableId
    private Long id;
    private Long mailId;
    private Long recipientId;
    private Boolean readFlag;
    private LocalDateTime readTime;

}
