package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundSaveReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnRefundConfirmReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnRefundFinishPreviewRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleRefundMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleReturnMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * L75 退款收口（口径 b：保留累计口径 + 人工确认完成）单元测试
 *
 * 覆盖：预览口径（canConfirm 真/假、remaining 计算与下限 0）、确认接口六组、置位后建单被拒。
 * 应退上限走「仅退款（afterSaleType=2）」分支：cap = min(订单已收 − 订单已退, 退货单总价)，避免依赖 MES 额度提供者。
 */
class ErpSaleRefundServiceImplL75Test extends BaseMockitoUnitTest {

    private static final Long RETURN_ID = 15026L;
    private static final Long ORDER_ID = 15055L;
    private static final String RETURN_NO = "XSTH20261130000002";
    private static final Integer APPROVE = ErpAuditStatus.APPROVE.getStatus();
    private static final Integer PROCESS = ErpAuditStatus.PROCESS.getStatus();

    @InjectMocks
    private ErpSaleRefundServiceImpl saleRefundService;

    @Mock
    private ErpSaleRefundMapper saleRefundMapper;
    @Mock
    private ErpSaleReturnMapper saleReturnMapper;
    @Mock
    private ErpSaleOutMapper saleOutMapper;
    @Mock
    private ErpNoRedisDAO noRedisDAO;

    // ==================== 预览口径 ====================

    @Test
    @DisplayName("预览：可确认 → canConfirm=true，cap=总价 700.60，remaining=700.60−620=80.60")
    void testPreview_confirmable() {
        ErpSaleReturnDO saleReturn = buildReturn(APPROVE, true, false, "620", "700.60");
        stubReadPath(saleReturn, "2000"); // 订单已收 2000 → cap=min(2000−620, 700.60)=700.60
        stubPendingCount(0L);

        ErpSaleReturnRefundFinishPreviewRespVO vo = saleRefundService.getSaleRefundFinishPreview(RETURN_ID);

        assertEquals(RETURN_ID, vo.getId());
        assertEquals(RETURN_NO, vo.getNo());
        assertMoney("620", vo.getRefundedPrice());
        assertMoney("700.60", vo.getCapAmount());
        assertMoney("80.60", vo.getRemainingAmount());
        assertEquals(Boolean.TRUE, vo.getCanConfirm());
        assertNull(vo.getBlockReason());
        verify(saleReturnMapper, never()).selectByIdForUpdate(anyLong()); // 预览不加行锁
    }

    @Test
    @DisplayName("预览：货物环节未完成 → canConfirm=false 且原因指明货物环节；remaining 仍正常计算")
    void testPreview_blockedByGoodsUnfinished() {
        ErpSaleReturnDO saleReturn = buildReturn(APPROVE, false, false, "620", "700.60");
        stubReadPath(saleReturn, "2000");

        ErpSaleReturnRefundFinishPreviewRespVO vo = saleRefundService.getSaleRefundFinishPreview(RETURN_ID);

        assertEquals(Boolean.FALSE, vo.getCanConfirm());
        assertTrue(vo.getBlockReason().contains("货物收退"), vo.getBlockReason());
        assertMoney("80.60", vo.getRemainingAmount());
    }

    @Test
    @DisplayName("预览：refund_finished 已为 1 → canConfirm=false，原因=无需重复确认")
    void testPreview_alreadyFinished() {
        ErpSaleReturnDO saleReturn = buildReturn(APPROVE, true, true, "620", "700.60");
        stubReadPath(saleReturn, "2000");

        ErpSaleReturnRefundFinishPreviewRespVO vo = saleRefundService.getSaleRefundFinishPreview(RETURN_ID);

        assertEquals(Boolean.FALSE, vo.getCanConfirm());
        assertTrue(vo.getBlockReason().contains("无需重复确认"), vo.getBlockReason());
    }

    @Test
    @DisplayName("预览：已退超过应退上限（上限 380 < 已退 620）→ remaining 取下限 0，不为负")
    void testPreview_remainingFloorZero() {
        ErpSaleReturnDO saleReturn = buildReturn(APPROVE, true, false, "620", "700.60");
        stubReadPath(saleReturn, "1000"); // cap=min(1000−620, 700.60)=380

        ErpSaleReturnRefundFinishPreviewRespVO vo = saleRefundService.getSaleRefundFinishPreview(RETURN_ID);

        assertMoney("380", vo.getCapAmount());
        assertMoney("0", vo.getRemainingAmount());
    }

    @Test
    @DisplayName("预览：退货单不存在 → SALE_RETURN_NOT_EXISTS")
    void testPreview_notExists() {
        when(saleReturnMapper.selectById(RETURN_ID)).thenReturn(null);
        assertServiceCode(SALE_RETURN_NOT_EXISTS.getCode(),
                () -> saleRefundService.getSaleRefundFinishPreview(RETURN_ID));
    }

    // ==================== 确认接口六组 ====================

    @Test
    @DisplayName("确认①：未审核 → 拒，不置位")
    void testConfirm_rejectNotApproved() {
        ErpSaleReturnDO saleReturn = buildReturn(PROCESS, true, false, "620", "700.60");
        when(saleReturnMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(saleReturn);

        assertServiceCode(SALE_RETURN_REFUND_CONFIRM_NOT_APPROVE.getCode(),
                () -> saleRefundService.confirmSaleRefundFinished(buildConfirmReq(null)));
        verify(saleReturnMapper, never()).updateById(any(ErpSaleReturnDO.class));
    }

    @Test
    @DisplayName("确认②：goods_finished=0 → 拒")
    void testConfirm_rejectGoodsUnfinished() {
        ErpSaleReturnDO saleReturn = buildReturn(APPROVE, false, false, "620", "700.60");
        when(saleReturnMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(saleReturn);

        assertServiceCode(SALE_RETURN_REFUND_CONFIRM_GOODS_UNFINISHED.getCode(),
                () -> saleRefundService.confirmSaleRefundFinished(buildConfirmReq(null)));
        verify(saleReturnMapper, never()).updateById(any(ErpSaleReturnDO.class));
    }

    @Test
    @DisplayName("确认③：存在待退款/失败可重试退款单 → 拒")
    void testConfirm_rejectPendingRefundExists() {
        ErpSaleReturnDO saleReturn = buildReturn(APPROVE, true, false, "620", "700.60");
        when(saleReturnMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(saleReturn);
        stubPendingCount(1L);

        assertServiceCode(SALE_RETURN_REFUND_CONFIRM_PENDING_REFUND_EXISTS.getCode(),
                () -> saleRefundService.confirmSaleRefundFinished(buildConfirmReq(null)));
        verify(saleReturnMapper, never()).updateById(any(ErpSaleReturnDO.class));
    }

    @Test
    @DisplayName("确认④：refundPrice=0（null 按 0）→ 拒")
    void testConfirm_rejectNoRefund() {
        ErpSaleReturnDO saleReturn = buildReturn(APPROVE, true, false, null, "700.60");
        when(saleReturnMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(saleReturn);
        stubPendingCount(0L);

        assertServiceCode(SALE_RETURN_REFUND_CONFIRM_NO_REFUND.getCode(),
                () -> saleRefundService.confirmSaleRefundFinished(buildConfirmReq(null)));
        verify(saleReturnMapper, never()).updateById(any(ErpSaleReturnDO.class));
    }

    @Test
    @DisplayName("确认⑤：校验全过 → refund_finished=1 且留痕（操作人/时间/备注）")
    void testConfirm_successWithTrace() {
        ErpSaleReturnDO saleReturn = buildReturn(APPROVE, true, false, "620", "700.60");
        when(saleReturnMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(saleReturn);
        stubPendingCount(0L);

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(9500L);
            saleRefundService.confirmSaleRefundFinished(buildConfirmReq("  质量折让，剩余差额不再追退  "));
        }

        ArgumentCaptor<ErpSaleReturnDO> captor = ArgumentCaptor.forClass(ErpSaleReturnDO.class);
        verify(saleReturnMapper).updateById(captor.capture());
        ErpSaleReturnDO updated = captor.getValue();
        assertEquals(RETURN_ID, updated.getId());
        assertEquals(Boolean.TRUE, updated.getRefundFinished());
        assertEquals(9500L, updated.getRefundConfirmUserId());
        assertNotNull(updated.getRefundConfirmTime());
        assertFalse(updated.getRefundConfirmTime().isAfter(LocalDateTime.now().plusSeconds(5)));
        assertEquals("质量折让，剩余差额不再追退", updated.getRefundConfirmRemark()); // 首尾空白已去除
        // 只动收口列：不改累计退款金额、不改关闭标记
        assertNull(updated.getRefundPrice());
        assertNull(updated.getClosed());
    }

    @Test
    @DisplayName("确认⑥：重复确认（refund_finished 已为 1）→ 幂等成功，不重复留痕")
    void testConfirm_idempotentWhenAlreadyFinished() {
        ErpSaleReturnDO saleReturn = buildReturn(APPROVE, true, true, "620", "700.60");
        when(saleReturnMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(saleReturn);

        assertDoesNotThrow(() -> saleRefundService.confirmSaleRefundFinished(buildConfirmReq("再次确认")));
        verify(saleReturnMapper, never()).updateById(any(ErpSaleReturnDO.class));
        verify(saleRefundMapper, never()).selectCountByReturnIdAndStatusIn(anyLong(), any());
    }

    @Test
    @DisplayName("确认：退货单不存在 → SALE_RETURN_NOT_EXISTS")
    void testConfirm_notExists() {
        when(saleReturnMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(null);
        assertServiceCode(SALE_RETURN_NOT_EXISTS.getCode(),
                () -> saleRefundService.confirmSaleRefundFinished(buildConfirmReq(null)));
    }

    // ==================== 建单拦截 ====================

    @Test
    @DisplayName("建单拦截：refund_finished=1 → 拒绝建单，不取号不插入")
    void testCreateRefund_rejectedWhenFinished() {
        ErpSaleReturnDO saleReturn = buildReturn(APPROVE, true, true, "620", "700.60");
        when(saleReturnMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(saleReturn);

        assertServiceCode(SALE_REFUND_RETURN_FINISHED.getCode(),
                () -> saleRefundService.createSaleRefund(buildRefundCreateReq("100")));

        verifyNoInteractions(noRedisDAO);
        verify(saleRefundMapper, never()).insert(any(ErpSaleRefundDO.class));
    }

    @Test
    @DisplayName("建单对照：refund_finished=0 → 不被 L75 拦截（走到取号与插入）")
    void testCreateRefund_notBlockedWhenNotFinished() {
        ErpSaleReturnDO saleReturn = buildReturn(APPROVE, true, false, "620", "700.60");
        when(saleReturnMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(saleReturn);
        // 建单路径只走锁定读；应退上限同「仅退款」口径（订单已收 2000 → cap=700.60）
        when(saleReturnMapper.selectListByOrderId(ORDER_ID)).thenReturn(List.of(saleReturn));
        when(saleOutMapper.selectListByOrderId(ORDER_ID)).thenReturn(List.of(
                new ErpSaleOutDO().setOrderId(ORDER_ID).setReceiptPrice(new BigDecimal("2000"))));
        when(saleRefundMapper.selectRefundPriceSumByReturnId(eq(RETURN_ID), any())).thenReturn(new BigDecimal("620"));
        when(noRedisDAO.generate(ErpNoRedisDAO.SALE_REFUND_NO_PREFIX)).thenReturn("TKD20261130000099");
        when(saleRefundMapper.selectByNo("TKD20261130000099")).thenReturn(null);

        assertDoesNotThrow(() -> saleRefundService.createSaleRefund(buildRefundCreateReq("80"))); // 80 ≤ 700.60−620

        verify(saleRefundMapper).insert(any(ErpSaleRefundDO.class));
    }

    // ==================== 辅助方法 ====================

    private ErpSaleReturnDO buildReturn(Integer status, boolean goodsFinished, boolean refundFinished,
                                         String refundPrice, String totalPrice) {
        return new ErpSaleReturnDO().setId(RETURN_ID).setNo(RETURN_NO).setStatus(status)
                .setOrderId(ORDER_ID).setAfterSaleType(2).setClosed(false)
                .setGoodsFinished(goodsFinished).setRefundFinished(refundFinished)
                .setRefundPrice(refundPrice == null ? null : new BigDecimal(refundPrice))
                .setTotalPrice(new BigDecimal(totalPrice));
    }

    /** 订单已收 = receiptPrice；订单已退 = 该退货单自身 refundPrice（selectListByOrderId 返回其本身） */
    private void stubReadPath(ErpSaleReturnDO saleReturn, String orderReceiptPrice) {
        when(saleReturnMapper.selectById(RETURN_ID)).thenReturn(saleReturn);
        when(saleReturnMapper.selectListByOrderId(ORDER_ID)).thenReturn(List.of(saleReturn));
        when(saleOutMapper.selectListByOrderId(ORDER_ID)).thenReturn(List.of(
                new ErpSaleOutDO().setOrderId(ORDER_ID).setReceiptPrice(new BigDecimal(orderReceiptPrice))));
    }

    private void stubPendingCount(long count) {
        when(saleRefundMapper.selectCountByReturnIdAndStatusIn(eq(RETURN_ID), any())).thenReturn(count);
    }

    private ErpSaleReturnRefundConfirmReqVO buildConfirmReq(String remark) {
        ErpSaleReturnRefundConfirmReqVO reqVO = new ErpSaleReturnRefundConfirmReqVO();
        reqVO.setId(RETURN_ID);
        reqVO.setRemark(remark);
        return reqVO;
    }

    private ErpSaleRefundSaveReqVO buildRefundCreateReq(String refundPrice) {
        ErpSaleRefundSaveReqVO reqVO = new ErpSaleRefundSaveReqVO();
        reqVO.setReturnId(RETURN_ID);
        reqVO.setRefundPrice(new BigDecimal(refundPrice));
        return reqVO;
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "expected " + expected + " but was " + actual);
    }

    private static void assertServiceCode(Integer expectCode, org.junit.jupiter.api.function.Executable executable) {
        ServiceException ex = assertThrows(ServiceException.class, executable);
        assertEquals(expectCode, ex.getCode());
    }

}
