package cn.iocoder.yudao.module.erp.service.purchase;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.in.ErpPurchaseInSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseInMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.stock.ErpStockRecordService;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.PURCHASE_IN_ORDER_ITEM_INVALID;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.PURCHASE_ORDER_ITEM_IN_EXCEED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * L160/L161：采购入库明细归属校验 + 超量并发加固（真实 H2 + 独立事务 + 行锁）
 */
@Import({ErpPurchaseInServiceImpl.class, ErpPurchaseOrderServiceImpl.class})
@EnableTransactionManagement
class ErpPurchaseInConcurrencyTest extends BaseDbUnitTest {

    private static final long PRODUCT_ID = 501L;
    private static final long OTHER_PRODUCT_ID = 502L;
    private static final long UNIT_ID = 601L;
    private static final long WAREHOUSE_ID = 801L;
    private static final long ACCOUNT_ID = 9001L;
    private static final long SUPPLIER_ID = 7001L;
    private static final Integer APPROVE = ErpAuditStatus.APPROVE.getStatus();
    private static final int WAIT_SECONDS = 10;

    @Resource
    private ErpPurchaseInService purchaseInService;
    @Resource
    private ErpPurchaseOrderMapper purchaseOrderMapper;
    @Resource
    private ErpPurchaseOrderItemMapper purchaseOrderItemMapper;
    @Resource
    private ErpPurchaseInMapper purchaseInMapper;

    @MockitoBean
    private ErpNoRedisDAO noRedisDAO;
    @MockitoBean
    private ErpProductService productService;
    @MockitoBean
    private ErpAccountService accountService;
    @MockitoBean
    private ErpStockRecordService stockRecordService;
    @MockitoBean
    private AdminUserApi adminUserApi;
    @MockitoBean
    private ErpSupplierService supplierService;

    private final AtomicInteger noSeq = new AtomicInteger();

    @BeforeEach
    void setUp() {
        ErpProductDO product = ErpProductDO.builder().id(PRODUCT_ID).name("测试产品").unitId(UNIT_ID).build();
        ErpProductDO other = ErpProductDO.builder().id(OTHER_PRODUCT_ID).name("另一产品").unitId(UNIT_ID).build();
        when(productService.validProductList(any())).thenReturn(List.of(product, other));
        when(productService.getProduct(anyLong())).thenAnswer(invocation ->
                PRODUCT_ID == (Long) invocation.getArgument(0) ? product : other);
        when(noRedisDAO.generate(anyString())).thenAnswer(invocation -> "TEST-MFIX-PI-" + noSeq.incrementAndGet());
    }

    @Test
    @DisplayName("L161：两单并发入库合计超限，一成一败且已入库数不变")
    void testConcurrentCreate_overLimit_oneFails() throws Exception {
        long orderId = givenOrder("PO-MFIX-1", "100");

        List<Throwable> errors = race(
                () -> purchaseInService.createPurchaseIn(req(orderId, 60)),
                () -> purchaseInService.createPurchaseIn(req(orderId, 60)));

        assertEquals(1, errors.size(), () -> "errors=" + errors);
        assertTrue(errors.get(0) instanceof ServiceException, () -> "errors=" + errors);
        assertEquals(PURCHASE_ORDER_ITEM_IN_EXCEED.getCode(), ((ServiceException) errors.get(0)).getCode());
        // 新建入库单为未审核，不改变已入库数量；只落一张入库单
        assertMoney("0", orderItem(orderId).getInCount());
        assertEquals(1, purchaseInMapper.selectListByOrderId(orderId).size());
    }

    @Test
    @DisplayName("L160：明细引用其它订单的订单行被拒绝，不落入库单")
    void testCreate_crossOrderItem_rejected() {
        long orderId = givenOrder("PO-MFIX-2", "100");
        long otherOrderId = givenOrder("PO-MFIX-3", "100");
        long foreignItemId = orderItem(otherOrderId).getId();

        ServiceException ex = assertThrows(ServiceException.class,
                () -> purchaseInService.createPurchaseIn(reqWithItem(orderId, foreignItemId, PRODUCT_ID, 10)));
        assertEquals(PURCHASE_IN_ORDER_ITEM_INVALID.getCode(), ex.getCode());
        assertTrue(purchaseInMapper.selectListByOrderId(orderId).isEmpty());
        assertMoney("0", orderItem(orderId).getInCount());
    }

    @Test
    @DisplayName("L160：订单行与产品不一致被拒绝，不落入库单")
    void testCreate_productMismatch_rejected() {
        long orderId = givenOrder("PO-MFIX-4", "100");
        long orderItemId = orderItem(orderId).getId();
        ServiceException ex = assertThrows(ServiceException.class,
                () -> purchaseInService.createPurchaseIn(reqWithItem(orderId, orderItemId, OTHER_PRODUCT_ID, 10)));
        assertEquals(PURCHASE_IN_ORDER_ITEM_INVALID.getCode(), ex.getCode());
        assertTrue(purchaseInMapper.selectListByOrderId(orderId).isEmpty());
        assertMoney("0", orderItem(orderId).getInCount());
    }

    @Test
    @DisplayName("L160：同一订单行重复明细先聚合再校验，聚合超限被拒绝")
    void testCreate_duplicateRows_aggregateOverLimit_rejected() {
        long orderId = givenOrder("PO-MFIX-5", "100");
        long orderItemId = orderItem(orderId).getId();

        ErpPurchaseInSaveReqVO reqVO = baseReq(orderId);
        reqVO.setItems(List.of(item(orderItemId, PRODUCT_ID, 60), item(orderItemId, PRODUCT_ID, 60)));
        ServiceException ex = assertThrows(ServiceException.class, () -> purchaseInService.createPurchaseIn(reqVO));
        assertEquals(PURCHASE_ORDER_ITEM_IN_EXCEED.getCode(), ex.getCode());
        assertTrue(purchaseInMapper.selectListByOrderId(orderId).isEmpty());
        assertMoney("0", orderItem(orderId).getInCount());
    }

    // ==================== 夹具 ====================

    private long givenOrder(String no, String count) {
        ErpPurchaseOrderDO order = ErpPurchaseOrderDO.builder().no(no).status(APPROVE)
                .supplierId(SUPPLIER_ID).accountId(ACCOUNT_ID)
                .inCount(BigDecimal.ZERO).returnCount(BigDecimal.ZERO).build();
        order.setDeleted(false);
        purchaseOrderMapper.insert(order);
        ErpPurchaseOrderItemDO orderItem = ErpPurchaseOrderItemDO.builder()
                .orderId(order.getId()).productId(PRODUCT_ID).productUnitId(UNIT_ID)
                .productPrice(BigDecimal.ONE).count(new BigDecimal(count))
                .totalPrice(new BigDecimal(count)).inCount(BigDecimal.ZERO)
                .returnCount(BigDecimal.ZERO).build();
        orderItem.setDeleted(false);
        purchaseOrderItemMapper.insert(orderItem);
        return order.getId();
    }

    private ErpPurchaseInSaveReqVO req(long orderId, int count) {
        ErpPurchaseInSaveReqVO reqVO = baseReq(orderId);
        reqVO.setItems(List.of(item(orderItem(orderId).getId(), PRODUCT_ID, count)));
        return reqVO;
    }

    private ErpPurchaseInSaveReqVO reqWithItem(long orderId, long orderItemId, long productId, int count) {
        ErpPurchaseInSaveReqVO reqVO = baseReq(orderId);
        reqVO.setItems(List.of(item(orderItemId, productId, count)));
        return reqVO;
    }

    private ErpPurchaseInSaveReqVO baseReq(long orderId) {
        ErpPurchaseInSaveReqVO reqVO = new ErpPurchaseInSaveReqVO();
        reqVO.setOrderId(orderId);
        reqVO.setAccountId(ACCOUNT_ID);
        reqVO.setInTime(LocalDateTime.now());
        reqVO.setRemark("TEST-MFIX-PURCHASEIN");
        return reqVO;
    }

    private ErpPurchaseInSaveReqVO.Item item(long orderItemId, long productId, int count) {
        ErpPurchaseInSaveReqVO.Item item = new ErpPurchaseInSaveReqVO.Item();
        item.setOrderItemId(orderItemId);
        item.setWarehouseId(WAREHOUSE_ID);
        item.setProductId(productId);
        item.setProductUnitId(UNIT_ID);
        item.setProductPrice(BigDecimal.ONE);
        item.setCount(new BigDecimal(count));
        return item;
    }

    private ErpPurchaseOrderItemDO orderItem(long orderId) {
        return purchaseOrderItemMapper.selectListByOrderId(orderId).get(0);
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    private List<Throwable> race(Runnable... actions) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(actions.length);
        CyclicBarrier barrier = new CyclicBarrier(actions.length);
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (Runnable action : actions) {
                futures.add(pool.submit(() -> {
                    try {
                        barrier.await(WAIT_SECONDS, TimeUnit.SECONDS);
                        action.run();
                    } catch (Throwable t) {
                        errors.add(t);
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get(WAIT_SECONDS * 3L, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS);
        }
        return errors;
    }
}