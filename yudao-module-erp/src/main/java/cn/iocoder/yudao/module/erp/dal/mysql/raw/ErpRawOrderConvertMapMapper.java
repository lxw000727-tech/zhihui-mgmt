package cn.iocoder.yudao.module.erp.dal.mysql.raw;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderConvertMapDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/**
 * ERP 原始订单转换映射 Mapper
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpRawOrderConvertMapMapper extends BaseMapperX<ErpRawOrderConvertMapDO> {

    default ErpRawOrderConvertMapDO selectByIdempotencyKey(String idempotencyKey) {
        return selectOne(ErpRawOrderConvertMapDO::getIdempotencyKey, idempotencyKey);
    }

    default List<ErpRawOrderConvertMapDO> selectListByRawItemId(Long rawItemId) {
        return selectList(ErpRawOrderConvertMapDO::getRawItemId, rawItemId);
    }

    default List<ErpRawOrderConvertMapDO> selectListByRawItemIds(Collection<Long> rawItemIds) {
        return selectList(new LambdaQueryWrapperX<ErpRawOrderConvertMapDO>()
                .in(ErpRawOrderConvertMapDO::getRawItemId, rawItemIds));
    }

    default List<ErpRawOrderConvertMapDO> selectListBySaleOrderId(Long saleOrderId) {
        return selectList(ErpRawOrderConvertMapDO::getSaleOrderId, saleOrderId);
    }

}