package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.api.event.ErpSaleOrderFlowCheckEvent;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderMapper;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_CLOSED_FAIL_NOT_APPROVE;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_NOT_EXISTS;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_PROCESS_FAIL;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_PROCESS_FAIL_EXISTS_OUT;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_PROCESS_FAIL_EXISTS_RETURN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link ErpSaleOrderServiceImpl} 流转校验发布方（L57b）：锁后对象接收 + 锁后权威复检
 */
class ErpSaleOrderServiceImplFlowCheckTest extends BaseMockitoUnitTest {

    private static final Long ORDER_ID = 10L;
    private static final String ORDER_NO = "XSDD20261130000001";
    private static final Integer APPROVE = ErpAuditStatus.APPROVE.getStatus();
    private static final Integer PROCESS = ErpAuditStatus.PROCESS.getStatus();

    @InjectMocks
    private ErpSaleOrderServiceImpl saleOrderService;

    @Mock
    private ErpSaleOrderMapper saleOrderMapper;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    // ==================== 反审核：锁后复检 ====================

    @Test
    @DisplayName("反审核：锁后对象为 null → SALE_ORDER_NOT_EXISTS（不 NPE）")
    void testUpdateStatus_unapprove_lockedNull() {
        when(saleOrderMapper.selectById(ORDER_ID)).thenReturn(buildOrder(APPROVE, false, 0, 0));
        when(saleOrderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(null);

        assertServiceCode(SALE_ORDER_NOT_EXISTS.getCode(), () -> saleOrderService.updateSaleOrderStatus(ORDER_ID, PROCESS));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("反审核：锁后状态已变（已等于目标状态）→ SALE_ORDER_PROCESS_FAIL")
    void testUpdateStatus_unapprove_statusAlreadyChanged() {
        when(saleOrderMapper.selectById(ORDER_ID)).thenReturn(buildOrder(APPROVE, false, 0, 0));
        // 锁等待期间被其它事务改成未审核
        when(saleOrderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(buildOrder(PROCESS, false, 0, 0));

        assertServiceCode(SALE_ORDER_PROCESS_FAIL.getCode(), () -> saleOrderService.updateSaleOrderStatus(ORDER_ID, PROCESS));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("反审核：锁后对象 outCount>0 → SALE_ORDER_PROCESS_FAIL_EXISTS_OUT")
    void testUpdateStatus_unapprove_outCountChanged() {
        when(saleOrderMapper.selectById(ORDER_ID)).thenReturn(buildOrder(APPROVE, false, 0, 0));
        when(saleOrderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(buildOrder(APPROVE, false, 5, 0));

        assertServiceCode(SALE_ORDER_PROCESS_FAIL_EXISTS_OUT.getCode(),
                () -> saleOrderService.updateSaleOrderStatus(ORDER_ID, PROCESS));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("反审核：锁后对象 returnCount>0 → SALE_ORDER_PROCESS_FAIL_EXISTS_RETURN")
    void testUpdateStatus_unapprove_returnCountChanged() {
        when(saleOrderMapper.selectById(ORDER_ID)).thenReturn(buildOrder(APPROVE, false, 0, 0));
        when(saleOrderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(buildOrder(APPROVE, false, 0, 3));

        assertServiceCode(SALE_ORDER_PROCESS_FAIL_EXISTS_RETURN.getCode(),
                () -> saleOrderService.updateSaleOrderStatus(ORDER_ID, PROCESS));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("反审核：锁后通过 → 事件单号与落库期望状态均取锁后对象")
    void testUpdateStatus_unapprove_happyPath() {
        when(saleOrderMapper.selectById(ORDER_ID)).thenReturn(buildOrder(APPROVE, false, 0, 0));
        // 锁后状态为 15（锁前读到 20）：落库期望状态必须是锁后的 15，否则乐观更新会失效
        ErpSaleOrderDO locked = buildOrder(APPROVE, false, 0, 0).setStatus(15).setNo(ORDER_NO + "-LOCKED");
        when(saleOrderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(locked);
        when(saleOrderMapper.updateByIdAndStatus(eq(ORDER_ID), any(), any())).thenReturn(1);

        saleOrderService.updateSaleOrderStatus(ORDER_ID, PROCESS);

        // 1. 事件：类型 UNAPPROVE、单号取锁后对象
        ErpSaleOrderFlowCheckEvent event = captureEvent();
        assertEquals(ErpSaleOrderFlowCheckEvent.Type.UNAPPROVE, event.getType());
        assertEquals(ORDER_NO + "-LOCKED", event.getOrderNo());
        // 2. 落库：期望状态为锁后状态 15
        ArgumentCaptor<Integer> statusCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(saleOrderMapper).updateByIdAndStatus(eq(ORDER_ID), statusCaptor.capture(), any());
        assertEquals(15, statusCaptor.getValue());
    }

    @Test
    @DisplayName("审核通过：不锁订单行、不发事件（逻辑不变）")
    void testUpdateStatus_approve_noLockNoEvent() {
        when(saleOrderMapper.selectById(ORDER_ID)).thenReturn(buildOrder(PROCESS, false, 0, 0));
        when(saleOrderMapper.updateByIdAndStatus(eq(ORDER_ID), any(), any())).thenReturn(1);

        saleOrderService.updateSaleOrderStatus(ORDER_ID, APPROVE);

        verify(saleOrderMapper, never()).selectByIdForUpdate(any());
        verifyNoInteractions(eventPublisher);
        ArgumentCaptor<Integer> statusCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(saleOrderMapper).updateByIdAndStatus(eq(ORDER_ID), statusCaptor.capture(), any());
        assertEquals(PROCESS, statusCaptor.getValue());
    }

    // ==================== 关闭：锁后复检 ====================

    @Test
    @DisplayName("关闭：锁后对象为 null → SALE_ORDER_NOT_EXISTS（不 NPE）")
    void testUpdateClosed_lockedNull() {
        when(saleOrderMapper.selectById(ORDER_ID)).thenReturn(buildOrder(APPROVE, false, 0, 0));
        when(saleOrderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(null);

        assertServiceCode(SALE_ORDER_NOT_EXISTS.getCode(), () -> saleOrderService.updateSaleOrderClosed(ORDER_ID, true));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("关闭：锁后状态非已审核 → SALE_ORDER_CLOSED_FAIL_NOT_APPROVE")
    void testUpdateClosed_lockedNotApprove() {
        when(saleOrderMapper.selectById(ORDER_ID)).thenReturn(buildOrder(APPROVE, false, 0, 0));
        when(saleOrderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(buildOrder(PROCESS, false, 0, 0));

        assertServiceCode(SALE_ORDER_CLOSED_FAIL_NOT_APPROVE.getCode(),
                () -> saleOrderService.updateSaleOrderClosed(ORDER_ID, true));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("关闭：锁后已关闭 → 幂等返回，不发事件、不落库")
    void testUpdateClosed_alreadyClosed() {
        when(saleOrderMapper.selectById(ORDER_ID)).thenReturn(buildOrder(APPROVE, false, 0, 0));
        when(saleOrderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(buildOrder(APPROVE, true, 0, 0));

        saleOrderService.updateSaleOrderClosed(ORDER_ID, true);

        verifyNoInteractions(eventPublisher);
        verify(saleOrderMapper, never()).updateById(any(ErpSaleOrderDO.class));
    }

    @Test
    @DisplayName("关闭：锁后通过 → 事件单号取锁后对象")
    void testUpdateClosed_happyPath() {
        when(saleOrderMapper.selectById(ORDER_ID)).thenReturn(buildOrder(APPROVE, false, 0, 0));
        when(saleOrderMapper.selectByIdForUpdate(ORDER_ID))
                .thenReturn(buildOrder(APPROVE, false, 0, 0).setNo(ORDER_NO + "-LOCKED"));

        saleOrderService.updateSaleOrderClosed(ORDER_ID, true);

        ErpSaleOrderFlowCheckEvent event = captureEvent();
        assertEquals(ErpSaleOrderFlowCheckEvent.Type.CLOSE, event.getType());
        assertEquals(ORDER_NO + "-LOCKED", event.getOrderNo());
    }

    // ==================== 辅助方法 ====================

    private ErpSaleOrderDO buildOrder(Integer status, boolean closed, long outCount, long returnCount) {
        return new ErpSaleOrderDO().setId(ORDER_ID).setNo(ORDER_NO).setStatus(status).setClosed(closed)
                .setOutCount(BigDecimal.valueOf(outCount)).setReturnCount(BigDecimal.valueOf(returnCount));
    }

    private ErpSaleOrderFlowCheckEvent captureEvent() {
        // 注意：发布方调用的是 publishEvent(ApplicationEvent) 重载（事件类继承 ApplicationEvent），
        // 断言必须按同一重载捕获，否则会误报「未调用」
        ArgumentCaptor<org.springframework.context.ApplicationEvent> captor =
                ArgumentCaptor.forClass(org.springframework.context.ApplicationEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        return (ErpSaleOrderFlowCheckEvent) captor.getValue();
    }

    private static void assertServiceCode(Integer expectCode, org.junit.jupiter.api.function.Executable executable) {
        ServiceException ex = assertThrows(ServiceException.class, executable);
        assertEquals(expectCode, ex.getCode());
    }

}
