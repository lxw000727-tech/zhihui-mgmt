package cn.iocoder.yudao.module.erp.dal.mysql.sale;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentItemDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/**
 * ERP 销售发运单明细 Mapper（平台定制）
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpSaleShipmentItemMapper extends BaseMapperX<ErpSaleShipmentItemDO> {

    default List<ErpSaleShipmentItemDO> selectListByShipmentId(Long shipmentId) {
        return selectList(ErpSaleShipmentItemDO::getShipmentId, shipmentId);
    }

    default List<ErpSaleShipmentItemDO> selectListByShipmentIds(Collection<Long> shipmentIds) {
        return selectList(ErpSaleShipmentItemDO::getShipmentId, shipmentIds);
    }

    /**
     * 查询出库单行在指定发运单集合内的发运明细（数量守恒复查用）
     */
    default List<ErpSaleShipmentItemDO> selectListByShipmentIdIn(Collection<Long> shipmentIds) {
        return selectList(new LambdaQueryWrapperX<ErpSaleShipmentItemDO>()
                .in(ErpSaleShipmentItemDO::getShipmentId, shipmentIds));
    }

    default void deleteByShipmentId(Long shipmentId) {
        delete(ErpSaleShipmentItemDO::getShipmentId, shipmentId);
    }

}
