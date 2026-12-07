package cn.iocoder.yudao.module.erp.service.sale.mq;

import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpShipmentNotifyDO;
import cn.iocoder.yudao.module.mq.service.outbox.MqOutboxAppend;
import cn.iocoder.yudao.module.mq.service.outbox.MqOutboxService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * 发运状态变更事件的生产端：**只写 outbox，不直接发 MQ**。
 *
 * <p>调用点都在发运 Service 的事务里，因此与状态变更同生共死：
 * 状态回滚则事件回滚，状态提交则事件必达（由 outbox 投递器保证）。
 *
 * <p>幂等键用 {@code shipment:{id}:{node}:{nodeId}}——nodeId 是每次动作新建的节点行 id，
 * 所以同一次动作重试不会重复通知，而下一次动作（哪怕同节点类型）仍会通知。
 *
 * @author 智慧管理平台
 */
@Slf4j
@Service
public class ErpShipmentNotifyEventPublisher {

    /** 事件业务类型，决定默认 routing key {@code tuopu.mq.shipment.status.changed} */
    public static final String BIZ_TYPE = "shipment.status.changed";

    @Resource
    private MqOutboxService outboxService;

    /**
     * 装车事件
     */
    public void publishLoaded(ErpSaleShipmentDO shipment, Long nodeId, LocalDateTime nodeTime) {
        publish(shipment, ErpShipmentNotifyDO.NODE_LOADED, nodeId, nodeTime, null);
    }

    /**
     * 发运（在途）事件
     */
    public void publishShipped(ErpSaleShipmentDO shipment, Long nodeId, LocalDateTime nodeTime) {
        publish(shipment, ErpShipmentNotifyDO.NODE_SHIPPED, nodeId, nodeTime, null);
    }

    /**
     * 签收事件
     *
     * @param signResult 1 全部签收 / 2 部分签收 / 3 全部拒收
     */
    public void publishSigned(ErpSaleShipmentDO shipment, Long nodeId, LocalDateTime nodeTime,
                              Integer signResult) {
        publish(shipment, ErpShipmentNotifyDO.NODE_SIGNED, nodeId, nodeTime, signResult);
    }

    private void publish(ErpSaleShipmentDO shipment, String node, Long nodeId,
                         LocalDateTime nodeTime, Integer signResult) {
        if (shipment == null || nodeId == null) {
            log.warn("[publish][发运单或节点为空，跳过通知：shipment={} node={}]", shipment, node);
            return;
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("shipmentId", shipment.getId());
        payload.put("shipmentNo", shipment.getNo());
        payload.put("orderId", shipment.getOrderId());
        payload.put("orderNo", shipment.getOrderNo());
        payload.put("node", node);
        payload.put("nodeId", nodeId);
        payload.put("nodeTime", (nodeTime == null ? LocalDateTime.now() : nodeTime).toString());
        if (signResult != null) {
            payload.put("signResult", signResult);
        }
        String eventKey = "shipment:" + shipment.getId() + ":" + node + ":" + nodeId;
        outboxService.append(MqOutboxAppend.builder()
                .bizType(BIZ_TYPE)
                .bizId(String.valueOf(shipment.getId()))
                .eventKey(eventKey)
                .payload(payload)
                .build());
        log.debug("[publish][发运单 {} 节点 {} 事件已入 outbox：{}]", shipment.getNo(), node, eventKey);
    }

}