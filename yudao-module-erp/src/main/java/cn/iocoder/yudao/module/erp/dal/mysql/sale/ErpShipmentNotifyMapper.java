package cn.iocoder.yudao.module.erp.dal.mysql.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpShipmentNotifyPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpShipmentNotifyDO;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;

/**
 * 发运通知 Mapper。
 *
 * <p>查询一律显式带 {@code receiverId}（我的通知），租户条件由租户拦截器按上下文补，
 * 消费端通过 {@code TenantUtils.execute(tenantId)} 保证上下文正确。
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpShipmentNotifyMapper extends BaseMapperX<ErpShipmentNotifyDO> {

    default PageResult<ErpShipmentNotifyDO> selectMyPage(ErpShipmentNotifyPageReqVO reqVO, Long receiverId) {
        return selectPage(reqVO, new LambdaQueryWrapperX<ErpShipmentNotifyDO>()
                .eq(ErpShipmentNotifyDO::getReceiverId, receiverId)
                .eqIfPresent(ErpShipmentNotifyDO::getReadStatus, reqVO.getReadStatus())
                .eqIfPresent(ErpShipmentNotifyDO::getNodeType, reqVO.getNodeType())
                .likeIfPresent(ErpShipmentNotifyDO::getShipmentNo, reqVO.getShipmentNo())
                .orderByDesc(ErpShipmentNotifyDO::getId));
    }

    default Long selectUnreadCount(Long receiverId) {
        return selectCount(new LambdaQueryWrapperX<ErpShipmentNotifyDO>()
                .eq(ErpShipmentNotifyDO::getReceiverId, receiverId)
                .eq(ErpShipmentNotifyDO::getReadStatus, false));
    }

    /**
     * 标记单条已读（只能改自己的，且只改未读的）
     */
    default int updateRead(Long id, Long receiverId, LocalDateTime readTime) {
        return update(new ErpShipmentNotifyDO().setReadStatus(true).setReadTime(readTime),
                new LambdaQueryWrapperX<ErpShipmentNotifyDO>()
                        .eq(ErpShipmentNotifyDO::getId, id)
                        .eq(ErpShipmentNotifyDO::getReceiverId, receiverId)
                        .eq(ErpShipmentNotifyDO::getReadStatus, false));
    }

    /**
     * 标记全部已读（只改自己的）
     */
    default int updateAllRead(Long receiverId, LocalDateTime readTime) {
        return update(new ErpShipmentNotifyDO().setReadStatus(true).setReadTime(readTime),
                new LambdaQueryWrapperX<ErpShipmentNotifyDO>()
                        .eq(ErpShipmentNotifyDO::getReceiverId, receiverId)
                        .eq(ErpShipmentNotifyDO::getReadStatus, false));
    }

}