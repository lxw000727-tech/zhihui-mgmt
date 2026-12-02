package cn.iocoder.yudao.module.erp.service.finance;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.payment.ErpFinancePaymentSaveReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.receipt.ErpFinanceReceiptSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseInDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseInMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.enums.common.ErpBizTypeEnum;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.purchase.ErpPurchaseInServiceImpl;
import cn.iocoder.yudao.module.erp.service.purchase.ErpPurchaseOrderServiceImpl;
import cn.iocoder.yudao.module.erp.service.purchase.ErpPurchaseReturnService;
import cn.iocoder.yudao.module.erp.service.purchase.ErpSupplierService;
import cn.iocoder.yudao.module.erp.service.sale.ErpCustomerService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderServiceImpl;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOutServiceImpl;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleReturnService;
import cn.iocoder.yudao.module.erp.service.stock.ErpStockRecordService;
import cn.iocoder.yudao.module.erp.service.stock.ErpStockService;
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

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.PURCHASE_IN_FAIL_PAYMENT_PRICE_EXCEED;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_OUT_FAIL_RECEIPT_PRICE_EXCEED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * L162：收款/付款聚合回写并发加固（真实 H2 + 独立事务 + 订单行锁）
 */
@Import({ErpFinanceReceiptServiceImpl.class, ErpFinancePaymentServiceImpl.class,
        ErpSaleOutServiceImpl.class, ErpPurchaseInServiceImpl.class,
        ErpSaleOrderServiceImpl.class, ErpPurchaseOrderServiceImpl.class})
@EnableTransactionManagement
class ErpFinanceReceiptPaymentConcurrencyTest extends BaseDbUnitTest {

    private static final long PRODUCT_ID = 501L;
    private static final long UNIT_ID = 601L;
    private static final long ACCOUNT_ID = 9001L;
    private static final long CUSTOMER_ID = 7001L;
    private static final long SUPPLIER_ID = 7002L;
    private static final Integer APPROVE = ErpAuditStatus.APPROVE.getStatus();
    private static final int WAIT_SECONDS = 10;

    @Resource
    private ErpFinanceReceiptService financeReceiptService;
    @Resource
    private ErpFinancePaymentService financePaymentService;
    @Resource
    private ErpSaleOrderMapper saleOrderMapper;
    @Resource
    private ErpSaleOrderItemMapper saleOrderItemMapper;
    @Resource
    private ErpSaleOutMapper saleOutMapper;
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
    private ErpCustomerService customerService;
    @MockitoBean
    private ErpSupplierService supplierService;
    @MockitoBean
    private ErpSaleReturnService saleReturnService;
    @MockitoBean
    private ErpPurchaseReturnService purchaseReturnService;
    @MockitoBean
    private ErpStockService stockService;
    @MockitoBean
    private ErpStockRecordService stockRecordService;
    @MockitoBean
    private AdminUserApi adminUserApi;

    private final AtomicInteger noSeq = new AtomicInteger();

    @BeforeEach
    void setUp() {
        ErpProductDO product = ErpProductDO.builder().id(PRODUCT_ID).name("测试产品").unitId(UNIT_ID).build();
        when(productService.validProductList(any())).thenReturn(List.of(product));
        when(productService.getProduct(PRODUCT_ID)).thenReturn(product);
        when(noRedisDAO.generate(anyString())).thenAnswer(invocation ->
                "TEST-MFIX-FIN-" + noSeq.incrementAndGet());
    }

    @Test
    @DisplayName("L162：两笔收款并发回写同一出库单，超收一笔被拒且不整值覆盖")
    void testConcurrentReceipt_overCollect_oneFails() throws Exception {
        long outId = givenApprovedSaleOut("XSCK-MFIX-1", "100");

        List<Throwable> errors = race(
                () -> financeReceiptService.createFinanceReceipt(receiptReq(outId, 60)),
                () -> financeReceiptService.createFinanceReceipt(receiptReq(outId, 60)));

        assertEquals(1, errors.size(), () -> "errors=" + errors);
        assertTrue(errors.get(0) instanceof ServiceException, () -> "errors=" + errors);
        assertEquals(SALE_OUT_FAIL_RECEIPT_PRICE_EXCEED.getCode(), ((ServiceException) errors.get(0)).getCode());
        assertMoney("60", saleOutMapper.selectById(outId).getReceiptPrice());
    }

    @Test
    @DisplayName("L162：两笔付款并发回写同一入库单，超付一笔被拒且不整值覆盖")
    void testConcurrentPayment_overPay_oneFails() throws Exception {
        long inId = givenApprovedPurchaseIn("CGRK-MFIX-1", "100");

        List<Throwable> errors = race(
                () -> financePaymentService.createFinancePayment(paymentReq(inId, 60)),
                () -> financePaymentService.createFinancePayment(paymentReq(inId, 60)));

        assertEquals(1, errors.size(), () -> "errors=" + errors);
        assertTrue(errors.get(0) instanceof ServiceException, () -> "errors=" + errors);
        assertEquals(PURCHASE_IN_FAIL_PAYMENT_PRICE_EXCEED.getCode(), ((ServiceException) errors.get(0)).getCode());
        assertMoney("60", purchaseInMapper.selectById(inId).getPaymentPrice());
    }

    // ==================== 夹具 ====================

    private long givenApprovedSaleOut(String no, String total) {
        ErpSaleOrderDO order = ErpSaleOrderDO.builder().no("SO-" + no).status(APPROVE)
                .customerId(CUSTOMER_ID).accountId(ACCOUNT_ID)
                .outCount(BigDecimal.ZERO).returnCount(BigDecimal.ZERO).deliveryStatus(0).build();
        order.setDeleted(false);
        saleOrderMapper.insert(order);
        ErpSaleOrderItemDO orderItem = ErpSaleOrderItemDO.builder()
                .orderId(order.getId()).productId(PRODUCT_ID).productUnitId(UNIT_ID)
                .productPrice(BigDecimal.ONE).count(new BigDecimal(total))
                .totalPrice(new BigDecimal(total)).outCount(new BigDecimal(total))
                .returnCount(BigDecimal.ZERO).build();
        orderItem.setDeleted(false);
        saleOrderItemMapper.insert(orderItem);

        ErpSaleOutDO saleOut = ErpSaleOutDO.builder().no(no).status(APPROVE)
                .orderId(order.getId()).orderNo(order.getNo()).customerId(CUSTOMER_ID)
                .totalPrice(new BigDecimal(total)).receiptPrice(BigDecimal.ZERO).build();
        saleOut.setDeleted(false);
        saleOutMapper.insert(saleOut);
        return saleOut.getId();
    }

    private long givenApprovedPurchaseIn(String no, String total) {
        ErpPurchaseOrderDO order = ErpPurchaseOrderDO.builder().no("PO-" + no).status(APPROVE)
                .supplierId(SUPPLIER_ID).accountId(ACCOUNT_ID)
                .inCount(new BigDecimal(total)).returnCount(BigDecimal.ZERO).build();
        order.setDeleted(false);
        purchaseOrderMapper.insert(order);
        ErpPurchaseOrderItemDO orderItem = ErpPurchaseOrderItemDO.builder()
                .orderId(order.getId()).productId(PRODUCT_ID).productUnitId(UNIT_ID)
                .productPrice(BigDecimal.ONE).count(new BigDecimal(total))
                .totalPrice(new BigDecimal(total)).inCount(new BigDecimal(total))
                .returnCount(BigDecimal.ZERO).build();
        orderItem.setDeleted(false);
        purchaseOrderItemMapper.insert(orderItem);

        ErpPurchaseInDO purchaseIn = ErpPurchaseInDO.builder().no(no).status(APPROVE)
                .orderId(order.getId()).orderNo(order.getNo()).supplierId(SUPPLIER_ID)
                .totalPrice(new BigDecimal(total)).paymentPrice(BigDecimal.ZERO).build();
        purchaseIn.setDeleted(false);
        purchaseInMapper.insert(purchaseIn);
        return purchaseIn.getId();
    }

    private ErpFinanceReceiptSaveReqVO receiptReq(long outId, int price) {
        ErpFinanceReceiptSaveReqVO reqVO = new ErpFinanceReceiptSaveReqVO();
        reqVO.setCustomerId(CUSTOMER_ID);
        reqVO.setAccountId(ACCOUNT_ID);
        reqVO.setReceiptTime(LocalDateTime.now());
        reqVO.setDiscountPrice(BigDecimal.ZERO);
        reqVO.setRemark("TEST-MFIX-RECEIPT");
        ErpFinanceReceiptSaveReqVO.Item item = new ErpFinanceReceiptSaveReqVO.Item();
        item.setBizType(ErpBizTypeEnum.SALE_OUT.getType());
        item.setBizId(outId);
        item.setReceiptPrice(new BigDecimal(price));
        reqVO.setItems(List.of(item));
        return reqVO;
    }

    private ErpFinancePaymentSaveReqVO paymentReq(long inId, int price) {
        ErpFinancePaymentSaveReqVO reqVO = new ErpFinancePaymentSaveReqVO();
        reqVO.setSupplierId(SUPPLIER_ID);
        reqVO.setAccountId(ACCOUNT_ID);
        reqVO.setPaymentTime(LocalDateTime.now());
        reqVO.setDiscountPrice(BigDecimal.ZERO);
        reqVO.setRemark("TEST-MFIX-PAYMENT");
        ErpFinancePaymentSaveReqVO.Item item = new ErpFinancePaymentSaveReqVO.Item();
        item.setBizType(ErpBizTypeEnum.PURCHASE_IN.getType());
        item.setBizId(inId);
        item.setPaymentPrice(new BigDecimal(price));
        reqVO.setItems(List.of(item));
        return reqVO;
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