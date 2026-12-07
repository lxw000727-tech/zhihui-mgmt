package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpShipmentNotifyPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpShipmentNotifyDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpShipmentNotifyMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Set;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SHIPMENT_NOTIFY_NOT_EXISTS;

/**
 * 发运通知 Service 实现。
 *
 * @author 智慧管理平台
 */
@Service
@Slf4j
public class ErpShipmentNotifyServiceImpl implements ErpShipmentNotifyService {

    @Resource
    private ErpShipmentNotifyMapper notifyMapper;

    @Override
    public PageResult<ErpShipmentNotifyDO> getMyPage(ErpShipmentNotifyPageReqVO reqVO, Long receiverId) {
        return notifyMapper.selectMyPage(reqVO, receiverId);
    }

    @Override
    public Long getUnreadCount(Long receiverId) {
        return notifyMapper.selectUnreadCount(receiverId);
    }

    @Override
    public void markRead(Long id, Long receiverId) {
        // 已读是幂等操作：已读过的再点一次不算错，只有"不存在或不是我的"才报错
        if (notifyMapper.updateRead(id, receiverId, LocalDateTime.now()) == 0) {
            ErpShipmentNotifyDO notify = notifyMapper.selectById(id);
            if (notify == null || !receiverId.equals(notify.getReceiverId())) {
                throw exception(SHIPMENT_NOTIFY_NOT_EXISTS);
            }
        }
    }

    @Override
    public int markAllRead(Long receiverId) {
        return notifyMapper.updateAllRead(receiverId, LocalDateTime.now());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int createForReceivers(ErpShipmentNotifyDO template, Set<Long> receiverIds) {
        if (receiverIds == null || receiverIds.isEmpty()) {
            log.warn("[createForReceivers][发运单 {} 节点 {} 没有接收人，跳过]",
                    template.getShipmentNo(), template.getNodeType());
            return 0;
        }
        int created = 0;
        for (Long receiverId : receiverIds) {
            ErpShipmentNotifyDO row = new ErpShipmentNotifyDO();
            row.setShipmentId(template.getShipmentId());
            row.setShipmentNo(template.getShipmentNo());
            row.setOrderId(template.getOrderId());
            row.setOrderNo(template.getOrderNo());
            row.setNodeType(template.getNodeType());
            row.setNodeTime(template.getNodeTime());
            row.setTitle(template.getTitle());
            row.setContent(template.getContent());
            row.setEventKey(template.getEventKey());
            row.setReceiverId(receiverId);
            row.setReadStatus(false);
            try {
                notifyMapper.insert(row);
                created++;
            } catch (DuplicateKeyException ex) {
                // 同一事件已给该接收人发过（重复投递/重试），按幂等跳过
                log.debug("[createForReceivers][eventKey={} receiver={} 已存在，跳过]",
                        template.getEventKey(), receiverId);
            }
        }
        return created;
    }

}