package cn.iocoder.yudao.module.mq.dal.mysql.outbox;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.mq.dal.dataobject.outbox.MqConsumedEventDO;
import org.apache.ibatis.annotations.Mapper;

/**
 * 消费幂等台账 Mapper。
 *
 * @author 拓普 ERP
 */
@Mapper
public interface MqConsumedEventMapper extends BaseMapperX<MqConsumedEventDO> {

}