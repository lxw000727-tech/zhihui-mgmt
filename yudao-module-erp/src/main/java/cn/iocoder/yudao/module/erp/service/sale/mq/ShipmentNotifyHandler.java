package cn.iocoder.yudao.module.erp.service.sale.mq;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.mq.core.MqEventEnvelope;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpShipmentNotifyDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderMapper;
import cn.iocoder.yudao.module.erp.service.sale.ErpShipmentNotifyService;
import cn.iocoder.yudao.module.mq.service.outbox.MqIdempotentConsumer;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 发运通知处理逻辑（事务边界在这里，消费端只负责租户上下文与异常传播）。
 *
 * <p>链路：幂等占位 → 解析事件 → 计算接收人（订单创建人 + 发运岗）→ 逐人落通知 → 标记完成。
 * 整段同一事务：任一步失败则占位回滚、消息重投后可再处理一次。
 *
 * @author 智慧管理平台
 */
@Slf4j
@Component
public class ShipmentNotifyHandler {

    /** 消费组名（幂等台账维度） */
    public static final String CONSUMER_GROUP = "erp.shipment-notify";
    /** 发运岗角色编码 */
    private static final Set<String> SHIP_ROLE_CODES = Set.of("ship_staff");

    @Resource
    private MqIdempotentConsumer idempotentConsumer;
    @Resource
    private ErpShipmentNotifyService notifyService;
    @Resource
    private ErpSaleOrderMapper saleOrderMapper;
    @Resource
    private PermissionApi permissionApi;

    @Transactional(rollbackFor = Exception.class)
    public void handle(MqEventEnvelope envelope) {
        if (!idempotentConsumer.tryAcquire(envelope.getEventKey(), CONSUMER_GROUP)) {
            log.debug("[handle][事件 {} 已处理过，跳过]", envelope.getEventKey());
            return;
        }
        Map<String, Object> payload = envelope.getPayload();
        if (payload == null) {
            log.warn("[handle][事件 {} 没有 payload，跳过]", envelope.getEventKey());
            idempotentConsumer.markDone(envelope.getEventKey(), CONSUMER_GROUP, "SKIPPED_NO_PAYLOAD");
            return;
        }
        String node = asString(payload.get("node"));
        Long shipmentId = asLong(payload.get("shipmentId"));
        Long orderId = asLong(payload.get("orderId"));
        if (node == null || shipmentId == null) {
            log.warn("[handle][事件 {} 缺少 node/shipmentId，跳过]", envelope.getEventKey());
            idempotentConsumer.markDone(envelope.getEventKey(), CONSUMER_GROUP, "SKIPPED_BAD_PAYLOAD");
            return;
        }

        ErpShipmentNotifyDO template = new ErpShipmentNotifyDO();
        template.setShipmentId(shipmentId);
        template.setShipmentNo(asString(payload.get("shipmentNo")));
        template.setOrderId(orderId);
        template.setOrderNo(asString(payload.get("orderNo")));
        template.setNodeType(node);
        template.setNodeTime(parseTime(asString(payload.get("nodeTime"))));
        template.setTitle(titleOf(node));
        template.setContent(contentOf(node, template, payload.get("signResult")));
        template.setEventKey(envelope.getEventKey());

        Set<Long> receivers = resolveReceivers(orderId);
        int created = notifyService.createForReceivers(template, receivers);
        idempotentConsumer.markDone(envelope.getEventKey(), CONSUMER_GROUP, "NOTIFIED_" + created);
        log.info("[handle][发运单 {} 节点 {} 已通知 {} 人（事件 {}）]",
                template.getShipmentNo(), node, created, envelope.getEventKey());
    }

    /**
     * 接收人 = 订单创建人 + 发运岗（ship_staff）成员；去重、剔除无效 id。
     */
    Set<Long> resolveReceivers(Long orderId) {
        Set<Long> receivers = new LinkedHashSet<>();
        if (orderId != null) {
            ErpSaleOrderDO order = saleOrderMapper.selectById(orderId);
            if (order != null && StrUtil.isNotBlank(order.getCreator())) {
                try {
                    long creatorId = Long.parseLong(order.getCreator().trim());
                    if (creatorId > 0) {
                        receivers.add(creatorId);
                    }
                } catch (NumberFormatException ex) {
                    // creator 不是用户 id（如 system:no-login-context），忽略
                    log.debug("[resolveReceivers][订单 {} creator={} 非用户 id，忽略]", orderId, order.getCreator());
                }
            }
        }
        receivers.addAll(permissionApi.getUserIdsByRoleCodes(SHIP_ROLE_CODES));
        receivers.remove(null);
        receivers.remove(0L);
        return receivers;
    }

    private String titleOf(String node) {
        return switch (node) {
            case ErpShipmentNotifyDO.NODE_LOADED -> "发运单已装车";
            case ErpShipmentNotifyDO.NODE_SHIPPED -> "发运单已发运";
            case ErpShipmentNotifyDO.NODE_SIGNED -> "发运单已签收";
            default -> "发运单状态变更";
        };
    }

    private String contentOf(String node, ErpShipmentNotifyDO template, Object signResultRaw) {
        String base = "发运单 " + StrUtil.blankToDefault(template.getShipmentNo(), String.valueOf(template.getShipmentId()))
                + (StrUtil.isBlank(template.getOrderNo()) ? "" : "（订单 " + template.getOrderNo() + "）");
        return switch (node) {
            case ErpShipmentNotifyDO.NODE_LOADED -> base + " 已装车，等待发运。";
            case ErpShipmentNotifyDO.NODE_SHIPPED -> base + " 已发运，运输中。";
            case ErpShipmentNotifyDO.NODE_SIGNED -> base + " 已签收：" + signResultText(signResultRaw) + "。";
            default -> base + " 状态已变更为 " + node + "。";
        };
    }

    private String signResultText(Object signResultRaw) {
        Integer signResult = asInt(signResultRaw);
        if (signResult == null) {
            return "签收完成";
        }
        return switch (signResult) {
            case 1 -> "全部签收";
            case 2 -> "部分签收";
            case 3 -> "全部拒收";
            default -> "签收完成";
        };
    }

    private LocalDateTime parseTime(String value) {
        if (StrUtil.isBlank(value)) {
            return LocalDateTime.now();
        }
        try {
            return LocalDateTime.parse(value);
        } catch (Exception ex) {
            return LocalDateTime.now();
        }
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null || StrUtil.isBlank(String.valueOf(value))) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Integer asInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null || StrUtil.isBlank(String.valueOf(value))) {
            return null;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

}