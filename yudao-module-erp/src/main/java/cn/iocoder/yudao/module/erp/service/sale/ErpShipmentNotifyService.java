package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpShipmentNotifyPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpShipmentNotifyDO;

import java.util.Set;

/**
 * 发运通知 Service。
 *
 * @author 智慧管理平台
 */
public interface ErpShipmentNotifyService {

    /**
     * 我的通知（倒序分页）
     */
    PageResult<ErpShipmentNotifyDO> getMyPage(ErpShipmentNotifyPageReqVO reqVO, Long receiverId);

    /**
     * 我的未读数
     */
    Long getUnreadCount(Long receiverId);

    /**
     * 标记单条已读（只能操作自己的通知）
     */
    void markRead(Long id, Long receiverId);

    /**
     * 标记全部已读
     */
    int markAllRead(Long receiverId);

    /**
     * 消费端落库：同一事件对多个接收人各生成一条，已存在则跳过（幂等）。
     *
     * @return 实际新增条数
     */
    int createForReceivers(ErpShipmentNotifyDO template, Set<Long> receiverIds);

}