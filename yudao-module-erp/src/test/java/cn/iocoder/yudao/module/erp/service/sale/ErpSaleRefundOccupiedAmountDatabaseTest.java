package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundSaveReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnRefundFinishPreviewRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleRefundMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleReturnMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.api.mes.ErpSaleReturnReceivedCapProvider;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.finance.ErpFinanceReceiptService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicInteger;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_REFUND_EXCEED_CAP;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * D 期第一章：退款收口预览与建单/执行的「占用额度」口径统一（L106）
 *
 * 修复前：预览 remaining = cap − refundPrice（只看已退），建单/执行 = cap − max(已退, 未取消退款单合计)，
 * 存在待退款单时预览高估剩余、按预览数建单被拒。
 * 本测试用真实 mapper SQL（H2）：退货单按「仅退款」分支取上限，避免依赖 MES 实收额度。
 */
@Import({ErpSaleRefundServiceImpl.class})
@EnableTransactionManagement
class ErpSaleRefundOccupiedAmountDatabaseTest extends BaseDbUnitTest {

    private static final long ORDER_ID = 9001L;
    /** 订单已收 200，退货单总价 100（仅退款分支）→ 应退上限恒为 min(200−已退, 100) = 100 */
    private static final String ORDER_RECEIVED = "200";
    private static final String CAP_TOTAL = "100";

    @Resource
    private ErpSaleRefundService saleRefundService;
    @Resource
    private ErpSaleReturnMapper saleReturnMapper;
    @Resource
    private ErpSaleRefundMapper saleRefundMapper;
    @Resource
    private ErpSaleOutMapper saleOutMapper;

    @MockitoBean
    private ErpSaleOrderService saleOrderService;
    @MockitoBean
    private ErpNoRedisDAO noRedisDAO;
    @MockitoBean
    private ErpAccountService accountService;
    @MockitoBean
    private ErpProductService productService;
    @MockitoBean
    private ErpSaleReturnService saleReturnService;
    @MockitoBean
    private ErpFinanceReceiptService financeReceiptService;
    @MockitoBean
    private ErpSaleReturnReceivedCapProvider receivedCapProvider;

    private final AtomicInteger noSeq = new AtomicInteger();

    @BeforeEach
    void stubNoGenerator() {
        when(noRedisDAO.generate(anyString())).thenAnswer(inv -> "TKD-D-TEST-" + noSeq.incrementAndGet());
    }

    // ==================== 契约：cap=100 / 已退 0 / 待退款 60 → 预览剩余 40 ====================

    @Test
    @DisplayName("预览：待退款 60 占用额度 → remaining=40（不再按 100 高估）")
    void testPreview_remainingDeductsPendingRefund() {
        long returnId = givenReturn("0");
        givenRefund(returnId, "60", ErpSaleRefundDO.STATUS_WAIT);

        ErpSaleReturnRefundFinishPreviewRespVO vo = saleRefundService.getSaleRefundFinishPreview(returnId);

        assertMoney(CAP_TOTAL, vo.getCapAmount());
        assertMoney("0", vo.getRefundedPrice()); // 已退款字段仍只反映实际已退
        assertMoney("40", vo.getRemainingAmount()); // 100 − max(0, 60)
        assertEquals(Long.valueOf(returnId), vo.getId());
    }

    @Test
    @DisplayName("建单：按预览剩余 40 建单成功")
    void testCreate_atPreviewRemaining_succeeds() {
        long returnId = givenReturn("0");
        givenRefund(returnId, "60", ErpSaleRefundDO.STATUS_WAIT);

        ErpSaleReturnRefundFinishPreviewRespVO preview = saleRefundService.getSaleRefundFinishPreview(returnId);
        Long refundId = saleRefundService.createSaleRefund(buildCreateReq(returnId, preview.getRemainingAmount()));

        assertNotNull(refundId);
        assertEquals(0, new BigDecimal("40").compareTo(saleRefundMapper.selectById(refundId).getRefundPrice()));
    }

    @Test
    @DisplayName("建单：超出预览剩余 1 元（41）被拒，错误码 SALE_REFUND_EXCEED_CAP")
    void testCreate_abovePreviewRemaining_rejected() {
        long returnId = givenReturn("0");
        givenRefund(returnId, "60", ErpSaleRefundDO.STATUS_WAIT);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> saleRefundService.createSaleRefund(buildCreateReq(returnId, new BigDecimal("41"))));
        assertEquals(SALE_REFUND_EXCEED_CAP.getCode(), ex.getCode()); // 1_020_204_002
        assertEquals(1, saleRefundMapper.selectListByReturnId(returnId).size()); // 只留原有待退款单
    }

    // ==================== 失败可重试占用 / 已取消不占用 / 取 max 语义 ====================

    @Test
    @DisplayName("预览：失败可重试单同样占用 → remaining=75")
    void testPreview_failRetryableRefundOccupies() {
        long returnId = givenReturn("0");
        givenRefund(returnId, "25", ErpSaleRefundDO.STATUS_FAIL_RETRYABLE);

        assertMoney("75", saleRefundService.getSaleRefundFinishPreview(returnId).getRemainingAmount());
    }

    @Test
    @DisplayName("预览：已取消单不占用 → remaining=100")
    void testPreview_canceledRefundDoesNotOccupy() {
        long returnId = givenReturn("0");
        givenRefund(returnId, "30", ErpSaleRefundDO.STATUS_CANCELED);

        assertMoney("100", saleRefundService.getSaleRefundFinishPreview(returnId).getRemainingAmount());
    }

    @Test
    @DisplayName("预览：已退 50 + 待退款 30 → 占用取 max=50，remaining=50（不叠加）")
    void testPreview_occupiedTakesMaxOfRefundedAndOpenRefunds() {
        long returnId = givenReturn("50");
        givenRefund(returnId, "30", ErpSaleRefundDO.STATUS_WAIT);

        ErpSaleReturnRefundFinishPreviewRespVO vo = saleRefundService.getSaleRefundFinishPreview(returnId);

        assertMoney("50", vo.getRefundedPrice());
        assertMoney("50", vo.getRemainingAmount());
    }

    // ==================== 辅助 ====================

    /** 建退货单（仅退款分支）：先给出订单已收金额，再建退货单 */
    private long givenReturn(String refundPrice) {
        givenOrderReceived();
        ErpSaleReturnDO saleReturn = new ErpSaleReturnDO()
                .setNo("XSTH-D-TEST").setStatus(ErpAuditStatus.APPROVE.getStatus())
                .setOrderId(ORDER_ID).setAfterSaleType(2).setClosed(false)
                .setGoodsFinished(true).setRefundFinished(false)
                .setTotalPrice(new BigDecimal(CAP_TOTAL)).setRefundPrice(new BigDecimal(refundPrice));
        saleReturnMapper.insert(saleReturn);
        return saleReturn.getId();
    }

    private void givenOrderReceived() {
        saleOutMapper.insert(new ErpSaleOutDO().setNo("XSCK-D-TEST").setOrderId(ORDER_ID)
                .setReceiptPrice(new BigDecimal(ORDER_RECEIVED)));
    }

    private void givenRefund(long returnId, String price, int status) {
        saleRefundMapper.insert(new ErpSaleRefundDO()
                .setNo("TKD-D-" + status + "-" + price).setReturnId(returnId)
                .setCustomerId(1L).setRefundPrice(new BigDecimal(price)).setStatus(status)
                .setInvoiceRedFlag(ErpSaleRefundDO.INVOICE_RED_NONE));
    }

    private ErpSaleRefundSaveReqVO buildCreateReq(long returnId, BigDecimal refundPrice) {
        ErpSaleRefundSaveReqVO reqVO = new ErpSaleRefundSaveReqVO();
        reqVO.setReturnId(returnId);
        reqVO.setRefundPrice(refundPrice);
        return reqVO;
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

}
