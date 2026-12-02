package cn.iocoder.yudao.module.erp.service.finance;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoiceRedReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoiceSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.finance.ErpFinanceInvoiceDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import cn.iocoder.yudao.module.erp.dal.mysql.finance.ErpFinanceInvoiceMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleRefundMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.enums.finance.ErpFinanceInvoiceBizTypeEnum;
import cn.iocoder.yudao.module.erp.enums.finance.ErpFinanceInvoiceStatusEnum;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.purchase.ErpPurchaseOrderServiceImpl;
import cn.iocoder.yudao.module.erp.service.purchase.ErpSupplierService;
import cn.iocoder.yudao.module.erp.service.sale.ErpCustomerService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderServiceImpl;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleRefundService;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

/**
 * L163：开票/红冲/作废并发与来源一致性加固（真实 H2 + 独立事务 + 行锁）
 */
@Import({ErpFinanceInvoiceServiceImpl.class, ErpSaleOrderServiceImpl.class, ErpPurchaseOrderServiceImpl.class})
@EnableTransactionManagement
class ErpFinanceInvoiceConcurrencyTest extends BaseDbUnitTest {

    private static final long PRODUCT_ID = 501L;
    private static final long UNIT_ID = 601L;
    private static final long ACCOUNT_ID = 9001L;
    private static final long CUSTOMER_ID = 7001L;
    private static final Integer APPROVE = ErpAuditStatus.APPROVE.getStatus();
    private static final Integer REFUND_SUCCESS = 1;
    private static final int WAIT_SECONDS = 10;

    @Resource
    private ErpFinanceInvoiceService invoiceService;
    @Resource
    private ErpFinanceInvoiceMapper invoiceMapper;
    @Resource
    private ErpSaleOrderMapper saleOrderMapper;
    @Resource
    private ErpSaleOrderItemMapper saleOrderItemMapper;
    @Resource
    private ErpSaleOutMapper saleOutMapper;
    @Resource
    private ErpSaleRefundMapper saleRefundMapper;
    @Resource
    private ErpPurchaseOrderMapper purchaseOrderMapper;
    @Resource
    private ErpPurchaseOrderItemMapper purchaseOrderItemMapper;

    @MockitoBean
    private ErpSaleRefundService saleRefundService;
    @MockitoBean
    private ErpNoRedisDAO noRedisDAO;
    @MockitoBean
    private ErpProductService productService;
    @MockitoBean
    private ErpCustomerService customerService;
    @MockitoBean
    private ErpAccountService accountService;
    @MockitoBean
    private ErpSupplierService supplierService;
    @MockitoBean
    private AdminUserApi adminUserApi;

    private final AtomicInteger noSeq = new AtomicInteger();

    @BeforeEach
    void setUp() {
        ErpProductDO product = ErpProductDO.builder().id(PRODUCT_ID).name("测试产品").unitId(UNIT_ID).build();
        org.mockito.Mockito.when(productService.validProductList(any())).thenReturn(List.of(product));
        org.mockito.Mockito.when(productService.getProduct(PRODUCT_ID)).thenReturn(product);
        org.mockito.Mockito.when(noRedisDAO.generate(org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> "TEST-MFIX-INV-" + noSeq.incrementAndGet());
    }

    @Test
    @DisplayName("L163：同源两笔蓝票并发，超开一笔被拒且已开票额等于成功票")
    void testConcurrentBlueInvoice_overIssue_oneFails() throws Exception {
        long outId = givenApprovedSaleOut("XSCK-MFIX-INV-1", "100");

        List<Throwable> errors = race(
                () -> invoiceService.createBlueInvoice(blueReq("INV-MFIX-B1", outId, 60)),
                () -> invoiceService.createBlueInvoice(blueReq("INV-MFIX-B2", outId, 60)));

        assertEquals(1, errors.size(), () -> "errors=" + errors);
        assertTrue(errors.get(0) instanceof ServiceException, () -> "errors=" + errors);
        assertEquals(INVOICE_OVER_BIZ_AMOUNT.getCode(), ((ServiceException) errors.get(0)).getCode());
        assertMoney("60", invoiceMapper.sumNormalTotalByBiz(
                ErpFinanceInvoiceBizTypeEnum.SALE_OUT.getType(), outId));
        assertMoney("60", saleOutMapper.selectById(outId).getInvoicePrice());
    }

    @Test
    @DisplayName("L163：同源两笔红票并发，超原票余额一笔被拒")
    void testConcurrentRedInvoice_overOriginal_oneFails() throws Exception {
        OutFixture fixture = givenInvoiceSource("XSCK-MFIX-INV-2", "100");
        long blueId = givenBlueInvoice("INV-MFIX-ORIG", fixture, 100);
        long refundA = givenRefund("TK-MFIX-A", fixture.orderId(), 60);
        long refundB = givenRefund("TK-MFIX-B", fixture.orderId(), 60);

        List<Throwable> errors = race(
                () -> invoiceService.createRedInvoice(redReq("INV-MFIX-R1", blueId, refundA, 60)),
                () -> invoiceService.createRedInvoice(redReq("INV-MFIX-R2", blueId, refundB, 60)));

        assertEquals(1, errors.size(), () -> "errors=" + errors);
        assertTrue(errors.get(0) instanceof ServiceException, () -> "errors=" + errors);
        assertEquals(INVOICE_RED_OVER_ORIGINAL.getCode(), ((ServiceException) errors.get(0)).getCode());
        assertEquals(1, invoiceMapper.selectNormalRedListByOriginalId(blueId).size());
    }

    @Test
    @DisplayName("L163：退款单与原蓝票不属于同一订单被拒绝")
    void testCreateRed_refundOrderMismatch_rejected() {
        OutFixture fixture = givenInvoiceSource("XSCK-MFIX-INV-3", "100");
        long blueId = givenBlueInvoice("INV-MFIX-ORIG-3", fixture, 100);
        long otherOrderId = givenApprovedSaleOut("XSCK-MFIX-INV-3B", "100");
        long refundId = givenRefund("TK-MFIX-3", otherOrderId, 60);
        // 退款单 orderId 指向另一订单；原蓝票 orderId 为首单
        ServiceException ex = assertThrows(ServiceException.class,
                () -> invoiceService.createRedInvoice(redReq("INV-MFIX-R3", blueId, refundId, 60)));
        assertEquals(INVOICE_RED_REFUND_ORDER_MISMATCH.getCode(), ex.getCode());
        assertTrue(invoiceMapper.selectNormalRedListByOriginalId(blueId).isEmpty());
    }

    @Test
    @DisplayName("L163：蓝票存在有效红字时禁止直接作废")
    void testVoidBlue_hasRed_rejected() {
        OutFixture fixture = givenInvoiceSource("XSCK-MFIX-INV-4", "100");
        long blueId = givenBlueInvoice("INV-MFIX-ORIG-4", fixture, 100);
        long refundId = givenRefund("TK-MFIX-4", fixture.orderId(), 60);
        givenRedInvoice("INV-MFIX-R4", blueId, refundId, fixture, 60);

        ServiceException ex = assertThrows(ServiceException.class, () -> invoiceService.voidInvoice(blueId));
        assertEquals(INVOICE_VOID_HAS_RED.getCode(), ex.getCode());
        assertEquals(ErpFinanceInvoiceStatusEnum.NORMAL.getStatus(), invoiceMapper.selectById(blueId).getStatus());
    }

    @Test
    @DisplayName("L163：红票作废且无其它有效红字时，回滚退款单红冲标记")
    void testVoidRed_noOtherRed_rollbackFlag() {
        OutFixture fixture = givenInvoiceSource("XSCK-MFIX-INV-5", "100");
        long blueId = givenBlueInvoice("INV-MFIX-ORIG-5", fixture, 100);
        long refundId = givenRefund("TK-MFIX-5", fixture.orderId(), 60);
        long redId = givenRedInvoice("INV-MFIX-R5", blueId, refundId, fixture, 60);

        invoiceService.voidInvoice(redId);

        assertEquals(ErpFinanceInvoiceStatusEnum.VOIDED.getStatus(), invoiceMapper.selectById(redId).getStatus());
        verify(saleRefundService).updateSaleRefundInvoiceRedFlag(refundId, 0);
    }

    // ==================== 夹具 ====================

    private OutFixture givenInvoiceSource(String no, String total) {
        ErpSaleOrderDO order = ErpSaleOrderDO.builder().no("SO-" + no).status(APPROVE)
                .customerId(CUSTOMER_ID).accountId(ACCOUNT_ID)
                .outCount(new BigDecimal(total)).returnCount(BigDecimal.ZERO).deliveryStatus(0).build();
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
                .totalPrice(new BigDecimal(total)).invoicePrice(BigDecimal.ZERO).build();
        saleOut.setDeleted(false);
        saleOutMapper.insert(saleOut);
        return new OutFixture(order.getId(), saleOut.getId());
    }

    private long givenApprovedSaleOut(String no, String total) {
        return givenInvoiceSource(no, total).outId();
    }

    private long givenBlueInvoice(String no, OutFixture fixture, int total) {
        ErpFinanceInvoiceDO invoice = ErpFinanceInvoiceDO.builder()
                .invoiceType(1).invoiceNo(no).issueDate(LocalDate.of(2026, 12, 2))
                .bizType(ErpFinanceInvoiceBizTypeEnum.SALE_OUT.getType()).bizId(fixture.outId())
                .bizNo("XSCK-MFIX").orderId(fixture.orderId()).orderNo("SO-MFIX")
                .partyId(CUSTOMER_ID).amountWithoutTax(new BigDecimal(total)).taxAmount(BigDecimal.ZERO)
                .totalAmount(new BigDecimal(total)).isRed(0)
                .status(ErpFinanceInvoiceStatusEnum.NORMAL.getStatus()).build();
        invoice.setDeleted(false);
        invoiceMapper.insert(invoice);
        return invoice.getId();
    }

    private long givenRedInvoice(String no, long blueId, long refundId, OutFixture fixture, int total) {
        ErpFinanceInvoiceDO invoice = ErpFinanceInvoiceDO.builder()
                .invoiceType(1).invoiceNo(no).issueDate(LocalDate.of(2026, 12, 2))
                .bizType(ErpFinanceInvoiceBizTypeEnum.SALE_OUT.getType()).bizId(fixture.outId())
                .bizNo("XSCK-MFIX").orderId(fixture.orderId()).orderNo("SO-MFIX")
                .partyId(CUSTOMER_ID).amountWithoutTax(new BigDecimal(total).negate())
                .taxAmount(BigDecimal.ZERO).totalAmount(new BigDecimal(total).negate())
                .isRed(1).originalInvoiceId(blueId).refundId(refundId).refundNo("TK-MFIX")
                .status(ErpFinanceInvoiceStatusEnum.NORMAL.getStatus()).build();
        invoice.setDeleted(false);
        invoiceMapper.insert(invoice);
        return invoice.getId();
    }

    private long givenRefund(String no, long orderId, int total) {
        ErpSaleRefundDO refund = ErpSaleRefundDO.builder().no(no).returnId(1L).returnNo("TH-MFIX")
                .orderId(orderId).orderNo("SO-MFIX").customerId(CUSTOMER_ID).accountId(ACCOUNT_ID)
                .refundPrice(new BigDecimal(total)).status(REFUND_SUCCESS).invoiceRedFlag(2).build();
        refund.setDeleted(false);
        saleRefundMapper.insert(refund);
        return refund.getId();
    }

    private ErpFinanceInvoiceSaveReqVO blueReq(String no, long outId, int total) {
        ErpFinanceInvoiceSaveReqVO reqVO = new ErpFinanceInvoiceSaveReqVO();
        reqVO.setInvoiceType(1);
        reqVO.setInvoiceNo(no);
        reqVO.setIssueDate(LocalDate.of(2026, 12, 2));
        reqVO.setBizType(ErpFinanceInvoiceBizTypeEnum.SALE_OUT.getType());
        reqVO.setBizId(outId);
        reqVO.setAmountWithoutTax(new BigDecimal(total));
        reqVO.setTaxAmount(BigDecimal.ZERO);
        reqVO.setTotalAmount(new BigDecimal(total));
        return reqVO;
    }

    private ErpFinanceInvoiceRedReqVO redReq(String no, long originalId, long refundId, int total) {
        ErpFinanceInvoiceRedReqVO reqVO = new ErpFinanceInvoiceRedReqVO();
        reqVO.setInvoiceNo(no);
        reqVO.setIssueDate(LocalDate.of(2026, 12, 2));
        reqVO.setOriginalInvoiceId(originalId);
        reqVO.setRefundId(refundId);
        reqVO.setAmountWithoutTax(new BigDecimal(total));
        reqVO.setTaxAmount(BigDecimal.ZERO);
        reqVO.setTotalAmount(new BigDecimal(total));
        return reqVO;
    }

    private record OutFixture(long orderId, long outId) {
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