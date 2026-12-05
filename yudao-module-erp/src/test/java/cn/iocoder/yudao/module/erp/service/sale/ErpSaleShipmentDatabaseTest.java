package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentCreateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentNodeCreateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentSignReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentNodeDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleShipmentMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.stock.ErpStockRecordService;
import cn.iocoder.yudao.module.erp.service.stock.ErpStockService;
import cn.iocoder.yudao.module.erp.service.stock.ErpWarehouseService;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static cn.iocoder.yudao.framework.test.core.util.AssertUtils.assertServiceException;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_OUT_PROCESS_FAIL_EXISTS_SHIPMENT;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_EXCEED_OUT_COUNT;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_OUT_NOT_APPROVE;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NODE_TIME_INVALID;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_SIGN_COUNT_INVALID;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_SIGN_DELTA_EMPTY;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_SIGN_NOT_FULL;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NODE_NOT_FORWARD;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_STATUS_INVALID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Real service beans, mapper SQL and transactions; no HTTP or security context. */
@Import({ErpSaleShipmentServiceImpl.class, ErpSaleShipmentNodeServiceImpl.class,
        ErpSaleOutServiceImpl.class})
@EnableTransactionManagement
class ErpSaleShipmentDatabaseTest extends BaseDbUnitTest {

    private static final long PRODUCT_ID = 99L;
    private static final long WAIT_SECONDS = 8;
    private static final int DELIVERY_STATUS = 2;
    private static final List<Integer> EXCLUDED = List.of(ErpSaleShipmentDO.STATUS_CANCELED);

    @Resource
    private ErpSaleShipmentService shipmentService;
    @Resource
    private ErpSaleShipmentNodeService nodeService;
    @Resource
    private ErpSaleOutService outService;
    @Resource
    private ErpSaleShipmentMapper shipmentMapper;
    @Resource
    private ErpSaleOutMapper outMapper;
    @Resource
    private ErpSaleOutItemMapper outItemMapper;
    @Resource
    private ErpSaleOrderMapper orderMapper;

    @MockitoBean
    private ErpNoRedisDAO noRedisDAO;
    @MockitoBean
    private ErpProductService productService;
    @MockitoBean
    private ErpWarehouseService warehouseService;
    @MockitoBean
    private ErpSaleOrderService orderService;
    @MockitoBean
    private ErpAccountService accountService;
    @MockitoBean
    private ErpStockService stockService;
    @MockitoBean
    private ErpStockRecordService stockRecordService;
    @MockitoBean
    private AdminUserApi adminUserApi;
    /** 阶段二第 2 部分：发运通知事件只写 outbox，单测用替身隔离 MQ 基建 */
    @MockitoBean
    private cn.iocoder.yudao.module.erp.service.sale.mq.ErpShipmentNotifyEventPublisher notifyEventPublisher;

    @BeforeEach
    void configureIsolatedCollaborators() {
        when(noRedisDAO.generate(ErpNoRedisDAO.SALE_SHIPMENT_NO_PREFIX)).thenAnswer(invocation -> uniqueNo("FY"));
        when(productService.getProduct(PRODUCT_ID)).thenReturn(new ErpProductDO().setName("Fixture product"));
    }

    @Test
    void testRegisterNode_partialThenFinishPersistsCountsAndManualMetadata() {
        long orderId = order();
        Out out = out(orderId, "10");
        long shipmentId = transit(out, "10");
        LocalDateTime time = shipmentService.getSaleShipment(shipmentId).getCurrentNodeTime();
        long arrivalId = nodeService.registerNode(node(shipmentId, 3, time));
        long itemId = item(shipmentId).getId();
        long partialId = nodeService.registerNode(signNode(shipmentId, 5, time, false, signItem(itemId, "4", "0")));
        assertEquals(ErpSaleShipmentDO.STATUS_TRANSIT, shipmentService.getSaleShipment(shipmentId).getStatus());
        assertEquals(3, shipmentService.getSaleShipment(shipmentId).getCurrentNode());
        assertQuantity("4", item(shipmentId).getSignedCount());
        assertEquals(0, outMapper.selectById(out.id()).getSignStatus());
        assertEquals(0, orderMapper.selectById(orderId).getSignStatus());
        assertServiceException(() -> nodeService.registerNode(signNode(shipmentId, 4, time.minusSeconds(1), true,
                signItem(itemId, "6", "0"))), SALE_SHIPMENT_NODE_TIME_INVALID, time);
        assertServiceException(() -> nodeService.registerNode(signNode(shipmentId, 4, time, true,
                signItem(itemId, "1", "0"))), SALE_SHIPMENT_SIGN_NOT_FULL);
        assertQuantity("4", item(shipmentId).getSignedCount()); // the failed finish rolled back the increment
        assertEquals(List.of(0, 1, 2, 3, 5), timelineStatuses(shipmentId));

        long finishId = nodeService.registerNode(signNode(shipmentId, 4, time, true, signItem(itemId, "6", "0")));
        var shipment = shipmentService.getSaleShipment(shipmentId);
        assertEquals(ErpSaleShipmentDO.STATUS_FINISHED, shipment.getStatus());
        assertEquals(ErpSaleShipmentDO.SIGN_RESULT_ALL_SIGNED, shipment.getSignResult());
        assertEquals(4, shipment.getCurrentNode());
        assertEquals(time, shipment.getCurrentNodeTime());
        assertQuantity("10", item(shipmentId).getSignedCount());
        assertQuantity("0", item(shipmentId).getRejectedCount());
        assertEquals(List.of(0, 1, 2, 3, 5, 4), timelineStatuses(shipmentId));
        var manual = shipmentService.getShipmentTimeline(shipmentId).subList(3, 6);
        assertEquals(List.of(arrivalId, partialId, finishId), manual.stream().map(ErpSaleShipmentNodeDO::getId).toList());
        for (var entry : manual) {
            assertEquals(time, entry.getOccurTime());
            assertEquals(1, entry.getSource());
            assertEquals("Fixture depot", entry.getLocation());
            assertEquals("Fixture node " + entry.getNodeStatus(), entry.getRemark());
        }
        assertEquals(1, outMapper.selectById(out.id()).getSignStatus());
        assertNotNull(outMapper.selectById(out.id()).getSignedTime());
        assertOrderRollup(orderId, 1);
    }

    @Test
    void testSignSaleShipment_sameRequestAccumulatesRepeatedItemAndRejectsNegativeDelta() {
        long shipmentId = transit(out(order(), "10"), "10");
        long itemId = item(shipmentId).getId();
        shipmentService.signSaleShipment(sign(shipmentId, false, signItem(itemId, "2", "0"), signItem(itemId, "3", "0")));
        assertQuantity("5", item(shipmentId).getSignedCount());
        assertServiceException(() -> shipmentService.signSaleShipment(sign(shipmentId, false, signItem(itemId, "-1", "0"))),
                SALE_SHIPMENT_SIGN_COUNT_INVALID, itemId);
        assertQuantity("5", item(shipmentId).getSignedCount());
        assertEquals(List.of(0, 1, 2, 5), timelineStatuses(shipmentId));
    }

    @Test
    void testConcurrentPartialSign_sameShipmentAccumulatesBothTransactions() throws Exception {
        long shipmentId = transit(out(order(), "10"), "10");
        long itemId = item(shipmentId).getId();
        race(() -> shipmentService.signSaleShipment(sign(shipmentId, false, signItem(itemId, "2", "0"))),
                () -> shipmentService.signSaleShipment(sign(shipmentId, false, signItem(itemId, "3", "0"))));
        assertQuantity("5", item(shipmentId).getSignedCount());
        assertEquals(ErpSaleShipmentDO.STATUS_TRANSIT, shipmentService.getSaleShipment(shipmentId).getStatus());
        assertEquals(List.of(0, 1, 2, 5, 5), timelineStatuses(shipmentId));
    }

    @Test
    void testConcurrentCreate_sameOutRejectsSecondOverCapacity() throws Exception {
        Out out = out(order(), "10");
        race(() -> {
                    try {
                        create(out, "6");
                    } catch (ServiceException expected) {
                        assertServiceException(() -> { throw expected; }, SALE_SHIPMENT_EXCEED_OUT_COUNT,
                                out.itemId(), "Fixture product", new BigDecimal("10.000000"),
                                new BigDecimal("6.00"), new BigDecimal("6"));
                    }
                }, () -> {
                    try {
                        create(out, "6");
                    } catch (ServiceException expected) {
                        assertServiceException(() -> { throw expected; }, SALE_SHIPMENT_EXCEED_OUT_COUNT,
                                out.itemId(), "Fixture product", new BigDecimal("10.000000"),
                                new BigDecimal("6.00"), new BigDecimal("6"));
                    }
                });
        var shipments = shipmentMapper.selectListByOutId(out.id(), EXCLUDED);
        assertEquals(1, shipments.size());
        assertQuantity("6", item(shipments.get(0).getId()).getCount());
    }

    @Test
    void testConcurrentCreateAndReverseAudit_sameOutBlocksReverseAudit() throws Exception {
        Out out = out(order(), "10");
        var status = ErpAuditStatus.PROCESS.getStatus();
        race(() -> {
            try {
                create(out, "10");
            } catch (ServiceException expected) {
                // 反审核先赢得锁时，建单会被"出库单未审核"拒绝，属合法交错
                assertEquals(SALE_SHIPMENT_OUT_NOT_APPROVE.getCode(), expected.getCode());
            }
        }, () -> {
            try {
                outService.updateSaleOutStatus(out.id(), status);
            } catch (ServiceException expected) {
                assertServiceException(() -> { throw expected; }, SALE_OUT_PROCESS_FAIL_EXISTS_SHIPMENT,
                        outMapper.selectById(out.id()).getNo());
            }
        });
        int shipmentCount = shipmentMapper.selectListByOutId(out.id(), EXCLUDED).size();
        int outStatus = outMapper.selectById(out.id()).getStatus();
        // 互斥不变量：不可能同时"反审核成功"和"存在发运单"
        assertTrue(shipmentCount == 1 || outStatus != ErpAuditStatus.APPROVE.getStatus(),
                "reverse audit succeeded while a shipment exists");
        if (outStatus == ErpAuditStatus.APPROVE.getStatus()) {
            assertEquals(1, shipmentCount);
            verifyNoInteractions(stockService, stockRecordService, orderService);
        }
    }

    @Test
    void testConcurrentFinish_splitShipmentsOnSameOutRollUp() throws Exception {
        long orderId = order();
        Out out = out(orderId, "10");
        long first = transit(out, "4");
        long second = transit(out, "6");
        race(() -> finish(first, "4", "0"), () -> finish(second, "6", "0"));
        assertQuantity("4", item(first).getSignedCount());
        assertQuantity("6", item(second).getSignedCount());
        assertEquals(ErpSaleShipmentDO.STATUS_FINISHED, shipmentService.getSaleShipment(first).getStatus());
        assertEquals(ErpSaleShipmentDO.STATUS_FINISHED, shipmentService.getSaleShipment(second).getStatus());
        assertEquals(1, outMapper.selectById(out.id()).getSignStatus());
        assertNotNull(outMapper.selectById(out.id()).getSignedTime());
        assertOrderRollup(orderId, 1);
    }

    @Test
    void testConcurrentFinish_splitOutsOnSameOrderRollUp() throws Exception {
        long orderId = order();
        Out first = out(orderId, "4");
        Out second = out(orderId, "6");
        long firstShipment = transit(first, "4");
        long secondShipment = transit(second, "6");
        race(() -> finish(firstShipment, "4", "0"), () -> finish(secondShipment, "5", "1"));
        assertEquals(1, outMapper.selectById(first.id()).getSignStatus());
        var secondOut = outMapper.selectById(second.id());
        assertEquals(3, secondOut.getSignStatus());
        assertEquals(shipmentService.getSaleShipment(secondShipment).getSignTime(), secondOut.getSignedTime());
        assertQuantity("5", item(secondShipment).getSignedCount());
        assertQuantity("1", item(secondShipment).getRejectedCount());
        assertOrderRollup(orderId, 3);
    }

    @Test
    void testFinishPartialSign_writesTerminalNode5AndBlocksFurtherNodes() {
        long shipmentId = transit(out(order(), "10"), "10");
        long itemId = item(shipmentId).getId();
        shipmentService.signSaleShipment(sign(shipmentId, true, signItem(itemId, "6", "4")));
        var shipment = shipmentService.getSaleShipment(shipmentId);
        assertEquals(ErpSaleShipmentDO.STATUS_FINISHED, shipment.getStatus());
        assertEquals(ErpSaleShipmentDO.SIGN_RESULT_PART_SIGNED, shipment.getSignResult());
        assertEquals(5, shipment.getCurrentNode());
        assertEquals(List.of(0, 1, 2, 5), timelineStatuses(shipmentId));
        assertEquals(shipment.getCurrentNodeTime(), shipmentService.getShipmentTimeline(shipmentId).get(3).getOccurTime());
        // 完成后登记任何节点都按状态拒绝，单头与时间线不变
        assertServiceException(() -> nodeService.registerNode(
                node(shipmentId, 3, shipment.getCurrentNodeTime())), SALE_SHIPMENT_STATUS_INVALID, shipmentId);
        assertEquals(5, shipmentService.getSaleShipment(shipmentId).getCurrentNode());
        assertEquals(List.of(0, 1, 2, 5), timelineStatuses(shipmentId));
    }

    @Test
    void testFinishRejectedSign_writesTerminalNode6() {
        long shipmentId = transit(out(order(), "10"), "10");
        long itemId = item(shipmentId).getId();
        shipmentService.signSaleShipment(sign(shipmentId, true, signItem(itemId, "0", "10")));
        var shipment = shipmentService.getSaleShipment(shipmentId);
        assertEquals(ErpSaleShipmentDO.STATUS_FINISHED, shipment.getStatus());
        assertEquals(ErpSaleShipmentDO.SIGN_RESULT_REJECTED, shipment.getSignResult());
        assertEquals(6, shipment.getCurrentNode());
        assertEquals(List.of(0, 1, 2, 6), timelineStatuses(shipmentId));
        assertServiceException(() -> nodeService.registerNode(
                node(shipmentId, 3, shipment.getCurrentNodeTime())), SALE_SHIPMENT_STATUS_INVALID, shipmentId);
        assertEquals(6, shipmentService.getSaleShipment(shipmentId).getCurrentNode());
    }

    @Test
    void testFinishAllSigned_writesTerminalNode4() {
        long shipmentId = transit(out(order(), "10"), "10");
        shipmentService.signSaleShipment(sign(shipmentId, true, signItem(item(shipmentId).getId(), "10", "0")));
        var shipment = shipmentService.getSaleShipment(shipmentId);
        assertEquals(ErpSaleShipmentDO.SIGN_RESULT_ALL_SIGNED, shipment.getSignResult());
        assertEquals(4, shipment.getCurrentNode());
        assertEquals(List.of(0, 1, 2, 4), timelineStatuses(shipmentId));
    }

    @Test
    void testRegisterProcessNode_allowedFromMilestone2AndKeepsHeadUnchanged() {
        long shipmentId = transit(out(order(), "10"), "10"); // 里程碑停在 2，未登记到达
        long itemId = item(shipmentId).getId();
        LocalDateTime time = shipmentService.getSaleShipment(shipmentId).getCurrentNodeTime();
        nodeService.registerNode(signNode(shipmentId, 5, time, false, signItem(itemId, "4", "0")));
        var shipment = shipmentService.getSaleShipment(shipmentId);
        assertEquals(ErpSaleShipmentDO.STATUS_TRANSIT, shipment.getStatus());
        assertEquals(2, shipment.getCurrentNode()); // 过程登记不回写单头
        assertEquals(time, shipment.getCurrentNodeTime());
        assertQuantity("4", item(shipmentId).getSignedCount());
        assertEquals(List.of(0, 1, 2, 5), timelineStatuses(shipmentId));
    }

    @Test
    void testRegisterProcessNode_rejectedBeforeMilestone2() {
        Out out = out(order(), "10");
        long shipmentId = create(out, "10");
        shipmentService.updateLoad(shipmentId); // 里程碑 1
        long itemId = item(shipmentId).getId();
        LocalDateTime time = shipmentService.getSaleShipment(shipmentId).getCurrentNodeTime();
        assertServiceException(() -> nodeService.registerNode(
                signNode(shipmentId, 5, time, false, signItem(itemId, "4", "0"))), SALE_SHIPMENT_NODE_NOT_FORWARD, 1, 5);
        assertEquals(1, shipmentService.getSaleShipment(shipmentId).getCurrentNode());
        assertQuantity("0", item(shipmentId).getSignedCount());
        assertEquals(List.of(0, 1), timelineStatuses(shipmentId));
    }

    @Test
    void testSignSaleShipment_zeroDeltaWithoutFinishIsRejectedOnBothEntries() {
        long shipmentId = transit(out(order(), "10"), "10");
        long itemId = item(shipmentId).getId();
        LocalDateTime time = shipmentService.getSaleShipment(shipmentId).getCurrentNodeTime();
        assertServiceException(() -> shipmentService.signSaleShipment(
                sign(shipmentId, false, signItem(itemId, "0", "0"))), SALE_SHIPMENT_SIGN_DELTA_EMPTY);
        assertServiceException(() -> nodeService.registerNode(
                signNode(shipmentId, 5, time, false, signItem(itemId, "0", "0"))), SALE_SHIPMENT_SIGN_DELTA_EMPTY);
        assertEquals(2, shipmentService.getSaleShipment(shipmentId).getCurrentNode());
        assertQuantity("0", item(shipmentId).getSignedCount());
        assertEquals(List.of(0, 1, 2), timelineStatuses(shipmentId));
    }

    @Test
    void testCreateSaleShipment_mergesSameOutItemIntoSingleLine() {
        Out out = out(order(), "10");
        var request = new ErpSaleShipmentCreateReqVO();
        request.setOutId(out.id());
        request.setDeliveryMethod(2);
        request.setCarrierName("Fixture carrier");
        var first = new ErpSaleShipmentCreateReqVO.Item();
        first.setOutItemId(out.itemId());
        first.setCount(new BigDecimal("4.00"));
        var second = new ErpSaleShipmentCreateReqVO.Item();
        second.setOutItemId(out.itemId());
        second.setCount(new BigDecimal("6.00"));
        request.setItems(List.of(first, second));
        long shipmentId = shipmentService.createSaleShipment(request);
        var items = shipmentService.getShipmentItemListByShipmentId(shipmentId);
        assertEquals(1, items.size());
        assertEquals(out.itemId(), items.get(0).getOutItemId());
        assertEquals(shipmentId, items.get(0).getShipmentId());
        assertQuantity("10.00", items.get(0).getCount());
        assertQuantity("10.00", shipmentService.getSaleShipment(shipmentId).getTotalCount());
    }

    @Test
    void testLegacyHeadProcessNode_arrivalThenFinishOverwritesHeadByFinalResult() {
        // 旧版数据：在途单的单头被旧代码写成过程节点 6
        long shipmentId = transit(out(order(), "10"), "10");
        LocalDateTime time = shipmentService.getSaleShipment(shipmentId).getCurrentNodeTime();
        shipmentMapper.updateById(new ErpSaleShipmentDO().setId(shipmentId).setCurrentNode(6).setCurrentNodeTime(time));
        // 再登记到达节点：以时间线最后一个里程碑(2)判断前进，单头改为 3
        nodeService.registerNode(node(shipmentId, 3, time));
        var shipment = shipmentService.getSaleShipment(shipmentId);
        assertEquals(ErpSaleShipmentDO.STATUS_TRANSIT, shipment.getStatus());
        assertEquals(3, shipment.getCurrentNode());
        assertEquals(List.of(0, 1, 2, 3), timelineStatuses(shipmentId));
        // 再全签完成：按最终结果覆盖单头为 4
        finish(shipmentId, "10", "0");
        shipment = shipmentService.getSaleShipment(shipmentId);
        assertEquals(ErpSaleShipmentDO.STATUS_FINISHED, shipment.getStatus());
        assertEquals(ErpSaleShipmentDO.SIGN_RESULT_ALL_SIGNED, shipment.getSignResult());
        assertEquals(4, shipment.getCurrentNode());
        assertEquals(List.of(0, 1, 2, 3, 4), timelineStatuses(shipmentId));
    }

    @Test
    void testLegacyHeadProcessNode_directFinishKeepsWorkingAndWritesTerminal() {
        // 旧版数据：单头为过程节点 5，不登记到达、直接以部分签收完成
        long shipmentId = transit(out(order(), "10"), "10");
        LocalDateTime time = shipmentService.getSaleShipment(shipmentId).getCurrentNodeTime();
        shipmentMapper.updateById(new ErpSaleShipmentDO().setId(shipmentId).setCurrentNode(5).setCurrentNodeTime(time));
        finish(shipmentId, "6", "4");
        var shipment = shipmentService.getSaleShipment(shipmentId);
        assertEquals(ErpSaleShipmentDO.STATUS_FINISHED, shipment.getStatus());
        assertEquals(ErpSaleShipmentDO.SIGN_RESULT_PART_SIGNED, shipment.getSignResult());
        assertEquals(5, shipment.getCurrentNode());
        assertEquals(List.of(0, 1, 2, 5), timelineStatuses(shipmentId));
    }

    @Test
    void testRegisterNode_finishPartialSignViaNodeApiWritesTerminalNode5() {
        long shipmentId = transit(out(order(), "10"), "10");
        LocalDateTime time = shipmentService.getSaleShipment(shipmentId).getCurrentNodeTime();
        nodeService.registerNode(signNode(shipmentId, 5, time, true, signItem(item(shipmentId).getId(), "6", "4")));
        var shipment = shipmentService.getSaleShipment(shipmentId);
        assertEquals(ErpSaleShipmentDO.STATUS_FINISHED, shipment.getStatus());
        assertEquals(ErpSaleShipmentDO.SIGN_RESULT_PART_SIGNED, shipment.getSignResult());
        assertEquals(5, shipment.getCurrentNode());
        assertEquals(time, shipment.getCurrentNodeTime());
        assertEquals(List.of(0, 1, 2, 5), timelineStatuses(shipmentId));
        var node = shipmentService.getShipmentTimeline(shipmentId).get(3);
        assertEquals(1, node.getSource()); // 手工登记入口 source=1
        assertEquals("Fixture signer", shipment.getSignPerson());
        assertQuantity("4", item(shipmentId).getRejectedCount());
    }

    @Test
    void testRegisterProcessNode_rejectedAtMilestone0() {
        Out out = out(order(), "10");
        long shipmentId = create(out, "10"); // 里程碑 0，尚未装车
        long itemId = item(shipmentId).getId();
        LocalDateTime time = shipmentService.getSaleShipment(shipmentId).getCurrentNodeTime();
        assertServiceException(() -> nodeService.registerNode(
                signNode(shipmentId, 5, time, false, signItem(itemId, "4", "0"))), SALE_SHIPMENT_NODE_NOT_FORWARD, 0, 5);
        var shipment = shipmentService.getSaleShipment(shipmentId);
        assertEquals(ErpSaleShipmentDO.STATUS_WAIT_LOAD, shipment.getStatus());
        assertEquals(0, shipment.getCurrentNode());
        assertQuantity("0", item(shipmentId).getSignedCount());
        assertEquals(List.of(0), timelineStatuses(shipmentId));
    }

    @Test
    void testSignSaleShipment_explicitGuardRejectsTransitShipmentNeverShipped() {
        // 脏数据：已装车(里程碑 1)的单被迁移/补录直接置为在途，未经 doShip
        Out out = out(order(), "10");
        long shipmentId = create(out, "10");
        shipmentService.updateLoad(shipmentId);
        shipmentMapper.updateById(new ErpSaleShipmentDO().setId(shipmentId).setStatus(ErpSaleShipmentDO.STATUS_TRANSIT));
        long itemId = item(shipmentId).getId();
        // 完成签收：被显式守卫拒绝，登记节点为映射的终态 4
        assertServiceException(() -> shipmentService.signSaleShipment(
                sign(shipmentId, true, signItem(itemId, "10", "0"))), SALE_SHIPMENT_NODE_NOT_FORWARD, 1, 4);
        // 过程登记：同样被拒
        assertServiceException(() -> shipmentService.signSaleShipment(
                sign(shipmentId, false, signItem(itemId, "4", "0"))), SALE_SHIPMENT_NODE_NOT_FORWARD, 1, 5);
        var shipment = shipmentService.getSaleShipment(shipmentId);
        assertEquals(ErpSaleShipmentDO.STATUS_TRANSIT, shipment.getStatus());
        assertEquals(1, shipment.getCurrentNode());
        assertQuantity("0", item(shipmentId).getSignedCount());
        assertEquals(List.of(0, 1), timelineStatuses(shipmentId));
        // 自提单（方式4）装车即完成，不经签收登记，不受该守卫影响
        long pickupId = createPickup(out(order(), "10"), "10");
        shipmentService.updateLoad(pickupId);
        var pickup = shipmentService.getSaleShipment(pickupId);
        assertEquals(ErpSaleShipmentDO.STATUS_FINISHED, pickup.getStatus());
        assertEquals(4, pickup.getCurrentNode());
        assertEquals(List.of(0, 1, 4), timelineStatuses(pickupId));
    }

    private long order() {
        var order = new ErpSaleOrderDO().setNo(uniqueNo("ORDER"))
                .setStatus(ErpAuditStatus.APPROVE.getStatus()).setDeliveryStatus(DELIVERY_STATUS).setSignStatus(0);
        orderMapper.insert(order);
        return order.getId();
    }

    private Out out(long orderId, String count) {
        var out = new ErpSaleOutDO().setNo(uniqueNo("OUT")).setOrderId(orderId).setBatchNo(1)
                .setStatus(ErpAuditStatus.APPROVE.getStatus()).setTotalCount(new BigDecimal(count))
                .setSignStatus(0).setReceiptPrice(BigDecimal.ZERO);
        outMapper.insert(out);
        var detail = new ErpSaleOutItemDO().setOutId(out.getId()).setCount(new BigDecimal(count)).setProductId(PRODUCT_ID);
        outItemMapper.insert(detail);
        return new Out(out.getId(), detail.getId());
    }

    private record Out(long id, long itemId) {}

    private long create(Out out, String count) {
        var request = new ErpSaleShipmentCreateReqVO();
        request.setOutId(out.id());
        request.setDeliveryMethod(2);
        request.setCarrierName("Fixture carrier");
        var detail = new ErpSaleShipmentCreateReqVO.Item();
        detail.setOutItemId(out.itemId());
        detail.setCount(new BigDecimal(count));
        request.setItems(List.of(detail));
        return shipmentService.createSaleShipment(request);
    }

    private long createPickup(Out out, String count) {
        var request = new ErpSaleShipmentCreateReqVO();
        request.setOutId(out.id());
        request.setDeliveryMethod(4);
        request.setPickupPerson("Fixture picker");
        request.setPickupPhone("13800000000");
        var detail = new ErpSaleShipmentCreateReqVO.Item();
        detail.setOutItemId(out.itemId());
        detail.setCount(new BigDecimal(count));
        request.setItems(List.of(detail));
        return shipmentService.createSaleShipment(request);
    }

    private long transit(Out out, String count) {
        long id = create(out, count);
        shipmentService.updateLoad(id);
        shipmentService.updateShip(id);
        return id;
    }

    private static ErpSaleShipmentNodeCreateReqVO node(long id, int status, LocalDateTime time) {
        var request = new ErpSaleShipmentNodeCreateReqVO();
        request.setId(id);
        request.setNodeStatus(status);
        request.setOccurTime(time);
        request.setLocation("Fixture depot");
        request.setRemark("Fixture node " + status);
        return request;
    }

    private static ErpSaleShipmentNodeCreateReqVO signNode(long id, int status, LocalDateTime time, boolean finish,
                                                           ErpSaleShipmentSignReqVO.Item item) {
        var request = node(id, status, time);
        request.setFinish(finish);
        request.setSignPerson("Fixture signer");
        request.setSignItems(List.of(item));
        return request;
    }

    private void finish(long id, String signed, String rejected) {
        shipmentService.signSaleShipment(sign(id, true, signItem(item(id).getId(), signed, rejected)));
    }

    private static ErpSaleShipmentSignReqVO sign(long id, boolean finish, ErpSaleShipmentSignReqVO.Item... items) {
        var request = new ErpSaleShipmentSignReqVO();
        request.setId(id);
        request.setFinish(finish);
        request.setSignPerson("Fixture signer");
        request.setItems(Arrays.asList(items));
        return request;
    }

    private static ErpSaleShipmentSignReqVO.Item signItem(long id, String signed, String rejected) {
        var item = new ErpSaleShipmentSignReqVO.Item();
        item.setItemId(id);
        item.setSignedCount(new BigDecimal(signed));
        item.setRejectedCount(new BigDecimal(rejected));
        item.setRemark("Fixture sign item");
        return item;
    }

    private ErpSaleShipmentItemDO item(long shipmentId) {
        var items = shipmentService.getShipmentItemListByShipmentId(shipmentId);
        assertEquals(1, items.size());
        return items.get(0);
    }

    private List<Integer> timelineStatuses(long shipmentId) {
        return shipmentService.getShipmentTimeline(shipmentId).stream().map(ErpSaleShipmentNodeDO::getNodeStatus).toList();
    }

    private void assertOrderRollup(long orderId, int expected) {
        var order = orderMapper.selectById(orderId);
        assertEquals(expected, order.getSignStatus());
        assertEquals(DELIVERY_STATUS, order.getDeliveryStatus());
    }

    private static void assertQuantity(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }

    private static String uniqueNo(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 16);
    }

    /**
     * 真实并发：两个线程同一栅栏放行后各自执行业务，再统一 join。
     * 不依赖引擎内部锁视图，直接断言并发执行后的最终一致性。
     */
    private void race(Runnable first, Runnable second) throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
        try {
            Future<?> a = workers.submit(() -> runRacing(barrier, first, failures));
            Future<?> b = workers.submit(() -> runRacing(barrier, second, failures));
            a.get(WAIT_SECONDS * 3L, TimeUnit.SECONDS);
            b.get(WAIT_SECONDS * 3L, TimeUnit.SECONDS);
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
        }
        for (Throwable failure : failures) {
            if (failure instanceof AssertionError error) {
                throw error;
            }
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure instanceof Exception checked) {
                throw checked;
            }
            throw new IllegalStateException(failure);
        }
    }

    private static void runRacing(CyclicBarrier barrier, Runnable action, List<Throwable> failures) {
        try {
            barrier.await(WAIT_SECONDS, TimeUnit.SECONDS);
            action.run();
        } catch (Throwable throwable) {
            failures.add(throwable);
        }
    }
}
