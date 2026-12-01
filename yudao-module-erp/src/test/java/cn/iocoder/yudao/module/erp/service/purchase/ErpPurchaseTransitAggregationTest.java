package cn.iocoder.yudao.module.erp.service.purchase;

import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order.ErpPurchaseTransitDetailRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseInDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseInItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpSupplierDO;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseInItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseInMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.stock.ErpStockRecordService;
import cn.iocoder.yudao.module.erp.service.purchase.ErpSupplierService;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * D 期第二章：采购在途（第③项）聚合口径、明细过滤、orderTime 与 in_count 并发回写
 *
 * 聚合与明细均走真实 mapper SQL（H2）；并发条目按任务口径使用 CyclicBarrier + 独立事务 + 超时，
 * 不依赖引擎内部锁视图，也不做压力式重试。
 */
@Import({ErpPurchaseOrderServiceImpl.class, ErpPurchaseInServiceImpl.class})
@EnableTransactionManagement
class ErpPurchaseTransitAggregationTest extends BaseDbUnitTest {

    private static final long PRODUCT_ID = 501L;
    private static final long PRODUCT_OTHER = 502L;
    private static final long SUPPLIER_ID = 701L;
    private static final long WAREHOUSE_ID = 801L;
    private static final int WAIT_SECONDS = 10;
    private static final Integer APPROVE = ErpAuditStatus.APPROVE.getStatus();
    private static final Integer PROCESS = ErpAuditStatus.PROCESS.getStatus();

    @Resource
    private ErpPurchaseOrderService purchaseOrderService;
    @Resource
    private ErpPurchaseInService purchaseInService;
    @Resource
    private ErpPurchaseOrderMapper purchaseOrderMapper;
    @Resource
    private ErpPurchaseOrderItemMapper purchaseOrderItemMapper;
    @Resource
    private ErpPurchaseInMapper purchaseInMapper;
    @Resource
    private ErpPurchaseInItemMapper purchaseInItemMapper;

    @MockitoBean
    private ErpNoRedisDAO noRedisDAO;
    @MockitoBean
    private ErpProductService productService;
    @MockitoBean
    private ErpSupplierService supplierService;
    @MockitoBean
    private ErpAccountService accountService;
    @MockitoBean
    private ErpStockRecordService stockRecordService;
    @MockitoBean
    private AdminUserApi adminUserApi;

    // ==================== 聚合口径（表驱动） ====================

    @ParameterizedTest(name = "[{index}] count={0}, inCount={1} → transit={2}")
    @CsvSource(value = {"10, 4, 6", "10, 10, 0", "10, 12, 0", "10, NULL, 10"}, nullValues = "NULL")
    @DisplayName("聚合：未到数 = 订购 − 已入，负数截 0（NULL 按 0）")
    void testCountMap_notInCountAndFloorZero(String count, String inCount, String expected) {
        givenOrder(APPROVE, "CGDD-T-1", item(PRODUCT_ID, count, inCount));

        Map<Long, BigDecimal> transit = purchaseOrderService.getPurchaseTransitCountMap(List.of(PRODUCT_ID));

        assertEquals(1, transit.size());
        assertMoney(expected, transit.get(PRODUCT_ID));
    }

    @Test
    @DisplayName("聚合：只算已审核订单，未审核订单不计入")
    void testCountMap_onlyApprovedOrders() {
        givenOrder(APPROVE, "CGDD-T-A", item(PRODUCT_ID, "10", "4")); // 计入 6
        givenOrder(PROCESS, "CGDD-T-P", item(PRODUCT_ID, "10", "0")); // 不计入

        Map<Long, BigDecimal> transit = purchaseOrderService.getPurchaseTransitCountMap(List.of(PRODUCT_ID));

        assertMoney("6", transit.get(PRODUCT_ID));
    }

    @Test
    @DisplayName("聚合：productIds 过滤生效，未指定的产品不返回")
    void testCountMap_productFilter() {
        givenOrder(APPROVE, "CGDD-T-F", item(PRODUCT_ID, "10", "4"), item(PRODUCT_OTHER, "10", "7"));

        Map<Long, BigDecimal> filtered = purchaseOrderService.getPurchaseTransitCountMap(List.of(PRODUCT_ID));

        assertEquals(1, filtered.size());
        assertMoney("6", filtered.get(PRODUCT_ID));
    }

    // ==================== 明细：只列未到数 > 0，且带 orderTime ====================

    @Test
    @DisplayName("明细：只列未到数 > 0 的行，orderTime 取订单头采购时间")
    void testDetail_onlyRowsWithNotInGreaterThanZero() {
        LocalDateTime orderTime = LocalDateTime.of(2026, 11, 29, 9, 30);
        long orderId = givenOrderAt(APPROVE, "CGDD-T-D", orderTime,
                item(PRODUCT_ID, "10", "10"),   // 已到齐，不列
                item(PRODUCT_ID, "10", "4"),    // 未到 6，列
                item(PRODUCT_ID, "10", "12"));  // 超收，不列
        stubSupplier();

        List<ErpPurchaseTransitDetailRespVO> details =
                purchaseOrderService.getPurchaseTransitDetailList(PRODUCT_ID);

        assertEquals(1, details.size());
        ErpPurchaseTransitDetailRespVO row = details.get(0);
        assertEquals(orderId, row.getOrderId());
        assertEquals("CGDD-T-D", row.getOrderNo());
        assertMoney("6", row.getNotInCount());
        assertEquals(orderTime, row.getOrderTime()); // (a) 订单时间有值
    }

    @Test
    @DisplayName("明细：无已审核订单 → 空列表")
    void testDetail_emptyWhenNoApprovedOrder() {
        givenOrder(PROCESS, "CGDD-T-N", item(PRODUCT_ID, "10", "0"));

        assertTrue(purchaseOrderService.getPurchaseTransitDetailList(PRODUCT_ID).isEmpty());
    }

    // ==================== 并发：两笔入库回写 in_count 不丢更新 ====================

    @Test
    @DisplayName("并发：两笔入库（60 / 40）同时审核，in_count 最终应为 100（不丢更新）")
    void testConcurrentApprove_notLoseInCountUpdate() throws Exception {
        long orderId = givenOrder(APPROVE, "CGDD-T-C", item(PRODUCT_ID, "100", "0"));
        long orderItemId = purchaseOrderItemMapper.selectListByOrderId(orderId).get(0).getId();
        long firstInId = givenInbound(orderId, orderItemId, "60");
        long secondInId = givenInbound(orderId, orderItemId, "40");

        race(() -> purchaseInService.updatePurchaseInStatus(firstInId, APPROVE),
                () -> purchaseInService.updatePurchaseInStatus(secondInId, APPROVE));

        BigDecimal inCount = purchaseOrderItemMapper
                .selectListByOrderIds(List.of(orderId)).get(0).getInCount();
        BigDecimal transit = purchaseOrderService.getPurchaseTransitCountMap(List.of(PRODUCT_ID))
                .getOrDefault(PRODUCT_ID, BigDecimal.ZERO);
        // 期望：两道入库都已审核，已入 100、在途 0；订单头已入库数量同为 100
        assertMoney("100", inCount);
        assertMoney("100", purchaseOrderMapper.selectById(orderId).getInCount());
        assertMoney("0", transit);
    }

    @Test
    @DisplayName("对称：审核 +60 后反审核 -60，订单行与订单头的已入库数量均回到 0")
    void testApproveThenCancel_inCountBackToZero() {
        long orderId = givenOrder(APPROVE, "CGDD-T-S", item(PRODUCT_ID, "100", "0"));
        long orderItemId = purchaseOrderItemMapper.selectListByOrderId(orderId).get(0).getId();
        long inId = givenInbound(orderId, orderItemId, "60");

        purchaseInService.updatePurchaseInStatus(inId, APPROVE);
        assertMoney("60", purchaseOrderItemMapper.selectListByOrderIds(List.of(orderId)).get(0).getInCount());
        assertMoney("60", purchaseOrderMapper.selectById(orderId).getInCount());

        purchaseInService.updatePurchaseInStatus(inId, PROCESS);
        assertMoney("0", purchaseOrderItemMapper.selectListByOrderIds(List.of(orderId)).get(0).getInCount());
        assertMoney("0", purchaseOrderMapper.selectById(orderId).getInCount());
    }

    // ==================== 夹具 ====================

    private long givenOrder(Integer status, String no, ErpPurchaseOrderItemDO... items) {
        return givenOrderAt(status, no, LocalDateTime.of(2026, 11, 29, 8, 0), items);
    }

    private long givenOrderAt(Integer status, String no, LocalDateTime orderTime,
                              ErpPurchaseOrderItemDO... items) {
        ErpPurchaseOrderDO order = new ErpPurchaseOrderDO().setNo(no).setStatus(status)
                .setSupplierId(SUPPLIER_ID).setOrderTime(orderTime)
                .setTotalCount(BigDecimal.TEN).setTotalPrice(BigDecimal.TEN)
                .setInCount(BigDecimal.ZERO).setReturnCount(BigDecimal.ZERO);
        purchaseOrderMapper.insert(order);
        for (ErpPurchaseOrderItemDO item : items) {
            item.setOrderId(order.getId());
            purchaseOrderItemMapper.insert(item);
        }
        return order.getId();
    }

    private long givenInbound(long orderId, long orderItemId, String count) {
        ErpPurchaseInDO purchaseIn = new ErpPurchaseInDO().setNo("CGRK-T-" + count).setStatus(PROCESS)
                .setSupplierId(SUPPLIER_ID).setOrderId(orderId)
                .setTotalCount(new BigDecimal(count)).setTotalPrice(BigDecimal.ZERO);
        purchaseInMapper.insert(purchaseIn);
        purchaseInItemMapper.insert(new ErpPurchaseInItemDO().setInId(purchaseIn.getId())
                .setOrderItemId(orderItemId)
                .setProductId(PRODUCT_ID).setWarehouseId(WAREHOUSE_ID)
                .setCount(new BigDecimal(count)).setProductPrice(BigDecimal.ONE)
                .setTotalPrice(new BigDecimal(count)));
        return purchaseIn.getId();
    }

    private static ErpPurchaseOrderItemDO item(long productId, String count, String inCount) {
        return new ErpPurchaseOrderItemDO().setProductId(productId)
                .setCount(new BigDecimal(count))
                .setInCount(inCount == null ? null : new BigDecimal(inCount))
                .setProductPrice(BigDecimal.ONE).setTotalPrice(new BigDecimal(count))
                .setReturnCount(BigDecimal.ZERO);
    }

    private void stubSupplier() {
        ErpSupplierDO supplier = new ErpSupplierDO().setId(SUPPLIER_ID).setName("在途测试供应商");
        org.mockito.Mockito.when(supplierService.getSupplierMap(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Map.of(SUPPLIER_ID, supplier));
    }

    /** 两线程同一栅栏放行，各自独立事务（Bean 事务按线程绑定），统一超时 join */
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
        } catch (Throwable t) {
            failures.add(t);
        }
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

}
