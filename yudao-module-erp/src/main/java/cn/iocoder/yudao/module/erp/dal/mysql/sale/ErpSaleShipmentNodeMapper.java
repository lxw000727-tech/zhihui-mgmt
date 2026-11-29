package cn.iocoder.yudao.module.erp.dal.mysql.sale;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentNodeDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * ERP 发运运输节点 Mapper（拓普定制）
 *
 * @author 拓普定制
 */
@Mapper
public interface ErpSaleShipmentNodeMapper extends BaseMapperX<ErpSaleShipmentNodeDO> {

    /**
     * 按发运单查时间线：occur_time 正序、并列取 id 正序
     */
    default List<ErpSaleShipmentNodeDO> selectTimelineByShipmentId(Long shipmentId) {
        return selectList(new LambdaQueryWrapperX<ErpSaleShipmentNodeDO>()
                .eq(ErpSaleShipmentNodeDO::getShipmentId, shipmentId)
                .orderByAsc(ErpSaleShipmentNodeDO::getOccurTime)
                .orderByAsc(ErpSaleShipmentNodeDO::getId));
    }

    /**
     * 取发运单最新节点（当前节点 = occur_time 最大、并列取 id 最大）
     */
    default ErpSaleShipmentNodeDO selectLatestNode(Long shipmentId) {
        List<ErpSaleShipmentNodeDO> nodes = selectList(new LambdaQueryWrapperX<ErpSaleShipmentNodeDO>()
                .eq(ErpSaleShipmentNodeDO::getShipmentId, shipmentId)
                .orderByDesc(ErpSaleShipmentNodeDO::getOccurTime)
                .orderByDesc(ErpSaleShipmentNodeDO::getId));
        return nodes.isEmpty() ? null : nodes.get(0);
    }

}
