package cn.iocoder.yudao.module.erp.dal.mysql.sale;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentNodeDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * ERP 发运运输节点 Mapper（平台定制）
 *
 * @author 智慧管理平台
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

    /** 按发生时间、编号取最近节点。过程节点 5/6 不参与里程碑进度。 */
    default ErpSaleShipmentNodeDO selectLatestNode(Long shipmentId, boolean milestoneOnly) {
        return selectOne(new LambdaQueryWrapperX<ErpSaleShipmentNodeDO>()
                .eq(ErpSaleShipmentNodeDO::getShipmentId, shipmentId)
                .in(milestoneOnly, ErpSaleShipmentNodeDO::getNodeStatus, 1, 2, 3, 4)
                .orderByDesc(ErpSaleShipmentNodeDO::getOccurTime)
                .orderByDesc(ErpSaleShipmentNodeDO::getId)
                .last("LIMIT 1"));
    }

}
