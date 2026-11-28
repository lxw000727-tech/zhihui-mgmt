package cn.iocoder.yudao.module.system.dal.mysql.mail;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.system.dal.dataobject.mail.MailRecipientDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface MailRecipientMapper extends BaseMapperX<MailRecipientDO> {

    default List<MailRecipientDO> selectListByRecipient(Long recipientId, Collection<Long> mailIds) {
        return selectList(new LambdaQueryWrapperX<MailRecipientDO>()
                .eq(MailRecipientDO::getRecipientId, recipientId)
                .inIfPresent(MailRecipientDO::getMailId, mailIds)
                .orderByDesc(MailRecipientDO::getId));
    }

    default List<MailRecipientDO> selectListByMailId(Long mailId) {
        return selectList(new LambdaQueryWrapperX<MailRecipientDO>().eq(MailRecipientDO::getMailId, mailId));
    }

    default MailRecipientDO selectByMailAndRecipient(Long mailId, Long recipientId) {
        return selectOne(new LambdaQueryWrapperX<MailRecipientDO>()
                .eq(MailRecipientDO::getMailId, mailId)
                .eq(MailRecipientDO::getRecipientId, recipientId));
    }

    default Long selectCountByRecipientAndRead(Long recipientId, Boolean readFlag) {
        return selectCount(new LambdaQueryWrapperX<MailRecipientDO>()
                .eq(MailRecipientDO::getRecipientId, recipientId)
                .eq(MailRecipientDO::getReadFlag, readFlag));
    }

    default MailRecipientDO selectLatestByRecipient(Long recipientId) {
        return selectOne(new LambdaQueryWrapperX<MailRecipientDO>()
                .eq(MailRecipientDO::getRecipientId, recipientId)
                .orderByDesc(MailRecipientDO::getId)
                .last("LIMIT 1"));
    }

}
