package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnItemDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleReturnItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleReturnMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleReturnService;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_ITEM_RETURN_EXCEED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * L151：销售退货超退并发加固（真实 H2 + 独立事务 + 行锁）
 */
@Import({ErpSaleReturnServiceImpl.class, ErpSaleOrderServiceImpl.class})
@EnableTransactionManagement
class ErpSaleReturnConcurrencyTest extends BaseDbUnitTest {

    private static final long PRODUCT_ID = 501L;
    private static final long UNIT_ID = 601L;
    private static final long WAREHOUSE_ID = 801L;
    private static final long ACCOUNT_ID = 9001L;
    private static final Integer APPROVE = ErpAuditStatus.APPROVE.getStatus();
    private static final Integer PROCESS = ErpAuditStatus.PROCESS.getStatus();
    private static final int WAIT_SECONDS = 10;

    @Resource
    private ErpSaleReturnService saleReturnService;
    @Resource
    private ErpSaleOrderMapper saleOrderMapper;
    @Resource
    private ErpSaleOrderItemMapper saleOrderItemMapper;
    @Resource
    private ErpSaleReturnMapper saleReturnMapper;
    @Resource
    private ErpSaleReturnItemMapper saleReturnItemMapper;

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
    private ErpCustomerService customerService;

    private final AtomicInteger noSeq = new AtomicInteger();

    @BeforeEach
    void setUp() {
        ErpProductDO product = ErpProductDO.builder().id(PRODUCT_ID).name("测试产品").unitId(UNIT_ID).build();
        when(productService.validProductList(any())).thenReturn(List.of(product));
        when(productService.getProduct(PRODUCT_ID)).thenReturn(product);
        when(noRedisDAO.generate(anyString())).thenAnswer(invocation -> "TEST-SR-" + noSeq.incrementAndGet());
    }

    @Test
    @DisplayName("两单并发创建合计超限：一成一败，计数等于成功单")
    void testConcurrentCreate_overLimit_oneFails() throws Exception {
        long orderId = givenOrder("SO-LOCK-1", "100");

        List<Throwable> errors = race(
                () -> saleReturnService.createSaleReturn(req(orderId, 60)),
                () -> saleReturnService.createSaleReturn(req(orderId, 60)));

        assertEquals(1, errors.size(), () -> "errors=" + errors);
        assertTrue(errors.get(0) instanceof ServiceException);
        assertEquals(SALE_ORDER_ITEM_RETURN_EXCEED.getCode(), ((ServiceException) errors.get(0)).getCode());
        assertMoney("60", orderItem(orderId).getReturnCount());
        assertEquals(1, saleReturnMapper.selectListByOrderId(orderId).size());
    }

    @Test
    @DisplayName("边界：恰好等于上限通过；再超 1 拒绝且计数不变")
    void testBoundary_equalPass_overOneRejected() {
        long orderId = givenOrder("SO-LOCK-2", "100");

        assertNotNull(saleReturnService.createSaleReturn(req(orderId, 60)));
        assertNotNull(saleReturnService.createSaleReturn(req(orderId, 40)));
        assertMoney("100", orderItem(orderId).getReturnCount());

        ServiceException ex = assertThrows(ServiceException.class,
                () -> saleReturnService.createSaleReturn(req(orderId, 1)));
        assertEquals(SALE_ORDER_ITEM_RETURN_EXCEED.getCode(), ex.getCode());
        assertReturnExceedMessage(ex, "销售订单项(测试产品)", "100", "1", "100", "0");
        assertMoney("100", orderItem(orderId).getReturnCount());
        assertEquals(2, saleReturnMapper.selectListByOrderId(orderId).size());
    }

    @Test
    @DisplayName("修改加量与创建并发：合计不超限时两单都成功")
    void testUpdateAndCreate_withinLimit_bothSucceed() throws Exception {
        long orderId = givenOrder("SO-LOCK-3", "60");
        Draft draft = givenDraftReturn(orderId, "20", "TEST-SR-DRAFT-1");

        List<Throwable> errors = race(
                () -> saleReturnService.updateSaleReturn(updateReq(draft, 40)),
                () -> saleReturnService.createSaleReturn(req(orderId, 20)));

        assertTrue(errors.isEmpty(), () -> "errors=" + errors);
        assertMoney("60", orderItem(orderId).getReturnCount());
        assertEquals(2, saleReturnMapper.selectListByOrderId(orderId).size());
    }

    @Test
    @DisplayName("删除与创建并发：计数等于新建剩余量")
    void testDeleteAndCreate_countConsistent() throws Exception {
        long orderId = givenOrder("SO-LOCK-4", "60");
        Draft draft = givenDraftReturn(orderId, "20", "TEST-SR-DRAFT-2");

        List<Throwable> errors = race(
                () -> saleReturnService.deleteSaleReturn(List.of(draft.returnId())),
                () -> saleReturnService.createSaleReturn(req(orderId, 40)));

        assertTrue(errors.isEmpty(), () -> "errors=" + errors);
        assertMoney("40", orderItem(orderId).getReturnCount());
        assertEquals(1, saleReturnMapper.selectListByOrderId(orderId).size());
    }

    @Test
    @DisplayName("不同订单行并发：互不阻塞，各自成功")
    void testDifferentOrders_bothSucceed() throws Exception {
        long orderA = givenOrder("SO-LOCK-5A", "100");
        long orderB = givenOrder("SO-LOCK-5B", "100");

        List<Throwable> errors = race(
                () -> saleReturnService.createSaleReturn(req(orderA, 60)),
                () -> saleReturnService.createSaleReturn(req(orderB, 60)));

        assertTrue(errors.isEmpty(), () -> "errors=" + errors);
        assertMoney("60", orderItem(orderA).getReturnCount());
        assertMoney("60", orderItem(orderB).getReturnCount());
    }

    // ==================== 夹具 ====================

    private long givenOrder(String no, String outCount) {
        ErpSaleOrderDO order = ErpSaleOrderDO.builder().no(no).status(APPROVE).customerId(1L)
                .outCount(new BigDecimal(outCount)).returnCount(BigDecimal.ZERO).build();
        order.setDeleted(false);
        saleOrderMapper.insert(order);
        ErpSaleOrderItemDO item = ErpSaleOrderItemDO.builder()
                .orderId(order.getId()).productId(PRODUCT_ID).productUnitId(UNIT_ID)
                .productPrice(BigDecimal.ONE).count(new BigDecimal(outCount))
                .totalPrice(new BigDecimal(outCount)).outCount(new BigDecimal(outCount))
                .returnCount(BigDecimal.ZERO).build();
        item.setDeleted(false);
        saleOrderItemMapper.insert(item);
        return order.getId();
    }

    private Draft givenDraftReturn(long orderId, String count, String no) {
        long orderItemId = orderItem(orderId).getId();
        ErpSaleReturnDO saleReturn = ErpSaleReturnDO.builder().no(no).status(PROCESS)
                .orderId(orderId).orderNo("SO-LOCK").customerId(1L).accountId(ACCOUNT_ID)
                .totalCount(new BigDecimal(count)).totalPrice(new BigDecimal(count))
                .afterSaleType(1).goodsFinished(false).refundFinished(false).closed(false).build();
        saleReturn.setDeleted(false);
        saleReturnMapper.insert(saleReturn);
        ErpSaleReturnItemDO item = ErpSaleReturnItemDO.builder()
                .returnId(saleReturn.getId()).orderItemId(orderItemId).warehouseId(WAREHOUSE_ID)
                .productId(PRODUCT_ID).productUnitId(UNIT_ID).productPrice(BigDecimal.ONE)
                .count(new BigDecimal(count)).totalPrice(new BigDecimal(count)).build();
        item.setDeleted(false);
        saleReturnItemMapper.insert(item);
        return new Draft(saleReturn.getId(), item.getId(), orderId, orderItemId);
    }

    private ErpSaleReturnSaveReqVO req(long orderId, int count) {
        ErpSaleReturnSaveReqVO reqVO = baseReq(orderId, count);
        reqVO.setItems(List.of(baseItem(orderItem(orderId).getId(), count)));
        return reqVO;
    }

    private ErpSaleReturnSaveReqVO updateReq(Draft draft, int count) {
        ErpSaleReturnSaveReqVO reqVO = baseReq(draft.orderId(), count);
        reqVO.setId(draft.returnId());
        ErpSaleReturnSaveReqVO.Item item = baseItem(draft.orderItemId(), count);
        item.setId(draft.itemId());
        reqVO.setItems(List.of(item));
        return reqVO;
    }

    private ErpSaleReturnSaveReqVO baseReq(long orderId, int count) {
        ErpSaleReturnSaveReqVO reqVO = new ErpSaleReturnSaveReqVO();
        reqVO.setOrderId(orderId);
        reqVO.setAccountId(ACCOUNT_ID);
        reqVO.setReturnTime(LocalDateTime.now());
        reqVO.setAfterSaleType(1);
        reqVO.setRemark("TEST-RETURNLOCK");
        return reqVO;
    }

    private ErpSaleReturnSaveReqVO.Item baseItem(long orderItemId, int count) {
        ErpSaleReturnSaveReqVO.Item item = new ErpSaleReturnSaveReqVO.Item();
        item.setOrderItemId(orderItemId);
        item.setWarehouseId(WAREHOUSE_ID);
        item.setProductId(PRODUCT_ID);
        item.setProductUnitId(UNIT_ID);
        item.setProductPrice(BigDecimal.ONE);
        item.setCount(new BigDecimal(count));
        return item;
    }

    private ErpSaleOrderItemDO orderItem(long orderId) {
        return saleOrderItemMapper.selectListByOrderId(orderId).get(0);
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    /** L152：退货超限文案必须按「此前已退 / 本次 / 上限 / 可退剩余」顺序给出正确数字 */
    private static void assertReturnExceedMessage(ServiceException ex, String prefix, String prior, String delta,
                                                  String limit, String remaining) {
        Matcher matcher = Pattern.compile("退货超限：此前已退\\(([^)]*)\\)，本次\\(([^)]*)\\)，上限\\(([^)]*)\\)，可退剩余\\(([^)]*)\\)")
                .matcher(ex.getMessage());
        assertTrue(matcher.find(), () -> "message=" + ex.getMessage());
        assertTrue(ex.getMessage().startsWith(prefix), () -> "message=" + ex.getMessage());
        assertMoney(prior, new BigDecimal(matcher.group(1)));
        assertMoney(delta, new BigDecimal(matcher.group(2)));
        assertMoney(limit, new BigDecimal(matcher.group(3)));
        assertMoney(remaining, new BigDecimal(matcher.group(4)));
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

    private record Draft(long returnId, long itemId, long orderId, long orderItemId) {
    }
}