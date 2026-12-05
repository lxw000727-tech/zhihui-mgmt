package cn.iocoder.yudao.module.erp.service.sale.mq;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.mq.core.MqEventEnvelope;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpShipmentNotifyPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpShipmentNotifyDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpShipmentNotifyMapper;
import cn.iocoder.yudao.module.erp.service.sale.ErpShipmentNotifyService;
import cn.iocoder.yudao.module.erp.service.sale.ErpShipmentNotifyServiceImpl;
import cn.iocoder.yudao.module.mq.service.outbox.MqIdempotentConsumer;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 发运通知（阶段二第 2 部分）核心行为。
 *
 * <p>覆盖：
 * <ol>
 *   <li>装车/发运/签收三个事件各生成通知，标题与正文正确；</li>
 *   <li>接收人 = 订单创建人 + 发运岗，去重；订单无创建人时只发发运岗；</li>
 *   <li>同一事件重复投递只一条通知（消费幂等）；</li>
 *   <li>已读/全部已读生效，且只能操作自己的通知（越权报错）；</li>
 *   <li>未读数与倒序分页。</li>
 * </ol>
 */
@Import({ErpShipmentNotifyServiceImpl.class, ShipmentNotifyHandler.class})
@EnableTransactionManagement
class ErpShipmentNotifyTest extends BaseDbUnitTest {

    private static final long ORDER_ID = 5001L;
    private static final long SHIPMENT_ID = 6001L;
    private static final long ORDER_CREATOR = 9525L;
    private static final long SHIP_USER_1 = 9718L;
    private static final long SHIP_USER_2 = 9719L;

    @Resource
    private ErpShipmentNotifyService notifyService;
    @Resource
    private ShipmentNotifyHandler handler;
    @Resource
    private ErpShipmentNotifyMapper notifyMapper;
    @Resource
    private ErpSaleOrderMapper saleOrderMapper;

    @MockitoBean
    private MqIdempotentConsumer idempotentConsumer;
    @MockitoBean
    private PermissionApi permissionApi;

    @Resource
    private javax.sql.DataSource dataSource;

    /** 测试上下文没有 JdbcTemplate 自动配置，手动包一层（只用于物理清表） */
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @BeforeEach
    void initJdbc() {
        jdbc = new org.springframework.jdbc.core.JdbcTemplate(dataSource);
    }

    @BeforeEach
    void setUp() {
        when(idempotentConsumer.tryAcquire(anyString(), eq(ShipmentNotifyHandler.CONSUMER_GROUP)))
                .thenReturn(true);
        when(permissionApi.getUserIdsByRoleCodes(any()))
                .thenReturn(new java.util.LinkedHashSet<>(List.of(SHIP_USER_1, SHIP_USER_2)));

        ErpSaleOrderDO order = new ErpSaleOrderDO();
        order.setId(ORDER_ID);
        order.setNo("XSDD20261205000001");
        order.setCreator(String.valueOf(ORDER_CREATOR));
        saleOrderMapper.insert(order);
    }

    // ========== 三节点 ==========

    @Test
    @DisplayName("装车事件：三人生成通知，标题/正文/节点正确")
    void loadedEvent_notifiesAll() {
        handler.handle(envelope("shipment:6001:LOADED:1", "LOADED", Map.of()));

        List<ErpShipmentNotifyDO> rows = notifyMapper.selectList(null);
        assertEquals(3, rows.size(), "订单创建人 + 两个发运岗 = 3 人");
        assertEquals(Set.of(ORDER_CREATOR, SHIP_USER_1, SHIP_USER_2),
                new java.util.LinkedHashSet<>(rows.stream().map(ErpShipmentNotifyDO::getReceiverId).toList()));
        rows.forEach(row -> {
            assertEquals("发运单已装车", row.getTitle());
            assertTrue(row.getContent().contains("YF20261205000001"), "正文应含发运单号：" + row.getContent());
            assertTrue(row.getContent().contains("已装车"));
            assertEquals("LOADED", row.getNodeType());
            assertFalse(row.getReadStatus());
            assertNull(row.getReadTime());
        });
    }

    @Test
    @DisplayName("发运事件：标题为已发运")
    void shippedEvent_title() {
        handler.handle(envelope("shipment:6001:SHIPPED:2", "SHIPPED", Map.of()));
        List<ErpShipmentNotifyDO> rows = notifyMapper.selectList(null);
        assertEquals(3, rows.size());
        rows.forEach(row -> {
            assertEquals("发运单已发运", row.getTitle());
            assertTrue(row.getContent().contains("运输中"));
        });
    }

    @Test
    @DisplayName("签收事件：按 signResult 落正文（全签/部分/全拒）")
    void signedEvent_signResultText() {
        handler.handle(envelope("shipment:6001:SIGNED:3", "SIGNED", Map.of("signResult", 1)));
        assertTrue(notifyMapper.selectList(null).get(0).getContent().contains("全部签收"));

        jdbc.update("DELETE FROM erp_shipment_notify");
        handler.handle(envelope("shipment:6001:SIGNED:4", "SIGNED", Map.of("signResult", 2)));
        assertTrue(notifyMapper.selectList(null).get(0).getContent().contains("部分签收"));

        jdbc.update("DELETE FROM erp_shipment_notify");
        handler.handle(envelope("shipment:6001:SIGNED:5", "SIGNED", Map.of("signResult", 3)));
        assertTrue(notifyMapper.selectList(null).get(0).getContent().contains("全部拒收"));
    }

    // ========== 接收人 ==========

    @Test
    @DisplayName("订单无创建人（或 creator 非用户 id）：只通知发运岗")
    void noOrderCreator_onlyShipStaff() {
        // 逻辑删除会留下行占用主键，这里物理清掉再插入新行
        jdbc.update("DELETE FROM erp_sale_order WHERE id = ?", ORDER_ID);
        ErpSaleOrderDO order = new ErpSaleOrderDO();
        order.setId(ORDER_ID);
        order.setNo("XSDD20261205000002");
        order.setCreator("system:no-login-context");
        saleOrderMapper.insert(order);

        assertEquals(Set.of(SHIP_USER_1, SHIP_USER_2), handler.resolveReceivers(ORDER_ID));
    }

    @Test
    @DisplayName("订单创建人本身就是发运岗：去重后不重复通知")
    void creatorAlsoShipStaff_deduped() {
        when(permissionApi.getUserIdsByRoleCodes(any()))
                .thenReturn(new java.util.LinkedHashSet<>(List.of(ORDER_CREATOR, SHIP_USER_1)));

        handler.handle(envelope("shipment:6001:LOADED:10", "LOADED", Map.of()));
        assertEquals(2, notifyMapper.selectList(null).size(), "创建人与发运岗重合只算一人");
    }

    // ========== 幂等 ==========

    @Test
    @DisplayName("同一事件重复投递：幂等台账挡住，不重复生成")
    void duplicateEvent_ignored() {
        // 第一次：正常处理
        handler.handle(envelope("shipment:6001:SHIPPED:20", "SHIPPED", Map.of()));
        assertEquals(3, notifyMapper.selectList(null).size());

        // 第二次：幂等台账说已处理过
        when(idempotentConsumer.tryAcquire(anyString(), eq(ShipmentNotifyHandler.CONSUMER_GROUP)))
                .thenReturn(false);
        handler.handle(envelope("shipment:6001:SHIPPED:20", "SHIPPED", Map.of()));
        assertEquals(3, notifyMapper.selectList(null).size(), "重复投递不得增加通知");
    }

    @Test
    @DisplayName("唯一键兜底：幂等台账失效时，(event_key, receiver_id) 也不会重复插入")
    void uniqueKeyIsSecondGuard() {
        handler.handle(envelope("shipment:6001:SIGNED:30", "SIGNED", Map.of("signResult", 1)));
        assertEquals(3, notifyMapper.selectList(null).size());

        // 模拟台账丢失（仍返回 true），唯一键应挡住重复插入
        handler.handle(envelope("shipment:6001:SIGNED:30", "SIGNED", Map.of("signResult", 1)));
        assertEquals(3, notifyMapper.selectList(null).size(), "唯一键必须兜住重复插入");
    }

    // ========== 已读 / 未读 / 分页 ==========

    @Test
    @DisplayName("未读数、已读、全部已读与倒序分页")
    void readFlowAndPaging() {
        handler.handle(envelope("shipment:6001:LOADED:40", "LOADED", Map.of()));
        handler.handle(envelope("shipment:6001:SHIPPED:41", "SHIPPED", Map.of()));

        Long receiver = ORDER_CREATOR;
        assertEquals(2L, notifyService.getUnreadCount(receiver));

        ErpShipmentNotifyPageReqVO reqVO = new ErpShipmentNotifyPageReqVO();
        reqVO.setPageNo(1);
        reqVO.setPageSize(10);
        var page = notifyService.getMyPage(reqVO, receiver);
        assertEquals(2, page.getList().size());
        // 倒序：后发生的 SHIPPED 在前
        assertEquals("SHIPPED", page.getList().get(0).getNodeType());

        // 单条已读
        notifyService.markRead(page.getList().get(0).getId(), receiver);
        assertEquals(1L, notifyService.getUnreadCount(receiver));

        // 重复已读不报错（幂等）
        notifyService.markRead(page.getList().get(0).getId(), receiver);
        assertEquals(1L, notifyService.getUnreadCount(receiver));

        // 全部已读
        assertEquals(1, notifyService.markAllRead(receiver));
        assertEquals(0L, notifyService.getUnreadCount(receiver));
    }

    @Test
    @DisplayName("越权：不能把别人的通知标记为已读")
    void cannotReadOthersNotify() {
        handler.handle(envelope("shipment:6001:LOADED:50", "LOADED", Map.of()));
        Long othersNotifyId = notifyMapper.selectList(null).stream()
                .filter(row -> row.getReceiverId().equals(SHIP_USER_1))
                .findFirst().orElseThrow().getId();

        ServiceException ex = assertThrows(ServiceException.class,
                () -> notifyService.markRead(othersNotifyId, ORDER_CREATOR));
        assertEquals(1_030_608_000, ex.getCode());

        // 被拒后仍是未读
        ErpShipmentNotifyDO untouched = notifyMapper.selectById(othersNotifyId);
        assertFalse(untouched.getReadStatus());
    }

    // ========== helpers ==========

    private MqEventEnvelope envelope(String eventKey, String node, Map<String, Object> extra) {
        Map<String, Object> payload = new java.util.HashMap<>(extra);
        payload.put("shipmentId", SHIPMENT_ID);
        payload.put("shipmentNo", "YF20261205000001");
        payload.put("orderId", ORDER_ID);
        payload.put("orderNo", "XSDD20261205000001");
        payload.put("node", node);
        payload.put("nodeId", 1);
        payload.put("nodeTime", LocalDateTime.now().toString());
        MqEventEnvelope envelope = new MqEventEnvelope();
        envelope.setEventKey(eventKey);
        envelope.setBizType("shipment.status.changed");
        envelope.setBizId(String.valueOf(SHIPMENT_ID));
        envelope.setTenantId(1L);
        envelope.setTraceId("");
        envelope.setPayload(payload);
        return envelope;
    }

}