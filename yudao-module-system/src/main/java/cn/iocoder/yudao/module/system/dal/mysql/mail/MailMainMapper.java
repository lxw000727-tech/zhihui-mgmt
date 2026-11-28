package cn.iocoder.yudao.module.system.dal.mysql.mail;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.system.dal.dataobject.mail.MailMainDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface MailMainMapper extends BaseMapperX<MailMainDO> {

    default PageResult<MailMainDO> selectPageBySender(Long senderId, Integer type, Long page, Long size) {
        return selectPage(new cn.iocoder.yudao.framework.common.pojo.PageParam() {{
            setPageNo(page.intValue());
            setPageSize(size.intValue());
        }}, new LambdaQueryWrapperX<MailMainDO>()
                .eq(MailMainDO::getSenderId, senderId)
                .eqIfPresent(MailMainDO::getType, type)
                .orderByDesc(MailMainDO::getId));
    }

    default List<MailMainDO> selectListByIds(Collection<Long> ids) {
        return selectList(new LambdaQueryWrapperX<MailMainDO>().in(MailMainDO::getId, ids));
    }

}
