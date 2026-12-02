package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.receipt.ErpFinanceReceiptSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleRefundMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleReturnMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.api.mes.ErpSaleReturnReceivedCapProvider;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.finance.ErpFinanceReceiptService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * D 期第三章：L90 退款单状态机四条（合法迁移 / 非法迁移 / 幂等 / 部分退款关闭链）
 *
 * 本类覆盖前三类（执行链路），第四类（关闭链）在 {@link ErpSaleReturnCloseChainDatabaseTest}。
 */
class ErpSaleRefundExecuteStateMachineTest extends BaseMockitoUnitTest {

    private static final Long REFUND_ID = 7001L;
    private static final Long RETURN_ID = 15026L;
    private static final Long ORDER_ID = 15055L;
    private static final String RETURN_NO = "XSTH20261130000002";
    private static final String REFUND_NO = "TKD20261201000001";
    private static final Integer APPROVE = ErpAuditStatus.APPROVE.getStatus();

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
    @Mock
    private ErpProductService productService;
    @Mock
    private ErpSaleReturnService saleReturnService;
    @Mock
    private ErpFinanceReceiptService financeReceiptService;
    @Mock
    private ErpAccountService accountService;
    @Mock
    private ErpSaleReturnReceivedCapProvider receivedCapProvider;

    @BeforeEach
    void injectSelfReference() {
        // 生产环境为 @Lazy 自注入（独立事务标记失败态）；单测里直接指向自身实例
        ReflectionTestUtils.setField(saleRefundService, "self", saleRefundService);
    }

    // ==================== 一、合法迁移 ====================

    @Test
    @DisplayName("合法迁移①：待退款(0) → 成功(1)，生成并审核负数冲抵收款单")
    void testExecute_waitToSuccess() {
        stubExecutePath(ErpSaleRefundDO.STATUS_WAIT, 1, "40");

        saleRefundService.executeSaleRefund(REFUND_ID);

        verify(saleRefundMapper).updateStatusByStatusIn(eq(REFUND_ID),
                eq(Arrays.asList(ErpSaleRefundDO.STATUS_WAIT, ErpSaleRefundDO.STATUS_FAIL_RETRYABLE)),
                any(ErpSaleRefundDO.class));
        ArgumentCaptor<ErpFinanceReceiptSaveReqVO> captor = ArgumentCaptor.forClass(ErpFinanceReceiptSaveReqVO.class);
        verify(financeReceiptService).createFinanceReceipt(captor.capture());
        verify(financeReceiptService).updateFinanceReceiptStatus(eq(100L), eq(ErpAuditStatus.APPROVE.getStatus()));
        // 冲抵金额为负、bizType=SALE_RETURN、receiptedPrice 记录冲抵前累计
        assertEquals(0, new BigDecimal("-40").compareTo(captor.getValue().getItems().get(0).getReceiptPrice()));
        assertEquals(0, BigDecimal.ZERO.compareTo(captor.getValue().getItems().get(0).getReceiptedPrice()));
        // 回填收款单号与成功时间
        ArgumentCaptor<ErpSaleRefundDO> updateCaptor = ArgumentCaptor.forClass(ErpSaleRefundDO.class);
        verify(saleRefundMapper).updateById(updateCaptor.capture());
        assertEquals(100L, updateCaptor.getValue().getReceiptId());
        assertNotNull(updateCaptor.getValue().getRefundTime());
    }

    @Test
    @DisplayName("合法迁移②：失败可重试(2) → 重试 → 成功(1)")
    void testExecute_failRetryableToSuccess() {
        stubExecutePath(ErpSaleRefundDO.STATUS_FAIL_RETRYABLE, 1, "40");

        saleRefundService.executeSaleRefund(REFUND_ID);

        verify(financeReceiptService).createFinanceReceipt(any(ErpFinanceReceiptSaveReqVO.class));
        verify(financeReceiptService).updateFinanceReceiptStatus(eq(100L), eq(ErpAuditStatus.APPROVE.getStatus()));
    }

    // ==================== 二、非法迁移拒绝 ====================

    @Test
    @DisplayName("非法迁移①：已成功(1)再执行 → SALE_REFUND_ALREADY_SUCCESS，不建冲抵收款单")
    void testExecute_alreadySuccessRejected() {
        ErpSaleRefundDO current = refund(ErpSaleRefundDO.STATUS_SUCCESS, "40");
        when(saleRefundMapper.selectById(REFUND_ID)).thenReturn(current);
        when(saleRefundMapper.updateStatusByStatusIn(anyLong(), any(), any())).thenReturn(0);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> saleRefundService.executeSaleRefund(REFUND_ID));
        assertEquals(SALE_REFUND_ALREADY_SUCCESS.getCode(), ex.getCode()); // 1_020_204_003

        verifyNoInteractions(financeReceiptService);
        verify(saleRefundMapper, never()).updateById(any(ErpSaleRefundDO.class));
    }

    @Test
    @DisplayName("非法迁移②：已取消(3)再执行 → SALE_REFUND_ALREADY_CANCELED，不建冲抵收款单")
    void testExecute_alreadyCanceledRejected() {
        ErpSaleRefundDO current = refund(ErpSaleRefundDO.STATUS_CANCELED, "40");
        when(saleRefundMapper.selectById(REFUND_ID)).thenReturn(current);
        when(saleRefundMapper.updateStatusByStatusIn(anyLong(), any(), any())).thenReturn(0);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> saleRefundService.executeSaleRefund(REFUND_ID));
        assertEquals(SALE_REFUND_ALREADY_CANCELED.getCode(), ex.getCode());

        verifyNoInteractions(financeReceiptService);
        verify(saleRefundMapper, never()).updateById(any(ErpSaleRefundDO.class));
    }

    // ==================== L144：执行前账户校验 ====================

    @Test
    @DisplayName("L144：执行时 accountId=null → SALE_REFUND_ACCOUNT_INVALID，不抢占、不建收款单")
    void testExecute_accountNullBlocked() {
        when(saleRefundMapper.selectById(REFUND_ID))
                .thenReturn(refund(ErpSaleRefundDO.STATUS_WAIT, "40").setAccountId(null));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> saleRefundService.executeSaleRefund(REFUND_ID));

        assertEquals(SALE_REFUND_ACCOUNT_INVALID.getCode(), ex.getCode());
        verify(saleRefundMapper, never()).updateStatusByStatusIn(anyLong(), any(), any());
        verify(saleRefundMapper, never()).updateById(any(ErpSaleRefundDO.class));
        verifyNoInteractions(accountService, financeReceiptService);
    }

    @Test
    @DisplayName("L144：执行时账户不存在/未启用 → SALE_REFUND_ACCOUNT_INVALID，不抢占、不建收款单")
    void testExecute_accountInvalidBlocked() {
        when(saleRefundMapper.selectById(REFUND_ID))
                .thenReturn(refund(ErpSaleRefundDO.STATUS_WAIT, "40").setAccountId(999L));
        doThrow(new ServiceException(ACCOUNT_NOT_EXISTS)).when(accountService).validateAccount(999L);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> saleRefundService.executeSaleRefund(REFUND_ID));

        assertEquals(SALE_REFUND_ACCOUNT_INVALID.getCode(), ex.getCode());
        verify(accountService).validateAccount(999L);
        verify(saleRefundMapper, never()).updateStatusByStatusIn(anyLong(), any(), any());
        verify(saleRefundMapper, never()).updateById(any(ErpSaleRefundDO.class));
        verifyNoInteractions(financeReceiptService);
    }

    // ==================== 三、幂等 ====================

    @Test
    @DisplayName("幂等：同单连续执行两次 → 只记一次账（冲抵收款单仅建一次）")
    void testExecute_idempotent_noDoubleAccounting() {
        // 第一次：待退款 → 抢占成功（1 行）
        stubExecutePath(ErpSaleRefundDO.STATUS_WAIT, 1, "40");
        saleRefundService.executeSaleRefund(REFUND_ID);
        // 第二次：状态已是成功，条件更新 0 行 → 明确报已成功
        when(saleRefundMapper.updateStatusByStatusIn(anyLong(), any(), any())).thenReturn(0);
        when(saleRefundMapper.selectById(REFUND_ID)).thenReturn(refund(ErpSaleRefundDO.STATUS_SUCCESS, "40"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> saleRefundService.executeSaleRefund(REFUND_ID));
        assertEquals(SALE_REFUND_ALREADY_SUCCESS.getCode(), ex.getCode());

        verify(financeReceiptService, times(1)).createFinanceReceipt(any(ErpFinanceReceiptSaveReqVO.class));
        verify(financeReceiptService, times(1)).updateFinanceReceiptStatus(anyLong(), any());
    }

    // ==================== 附加：达上限自动收口 ====================

    @Test
    @DisplayName("执行后累计退款达上限 → 自动回写 refund_finished（updateSaleReturnRefundFinished）")
    void testExecute_reachCapMarksRefundFinished() {
        stubExecutePath(ErpSaleRefundDO.STATUS_WAIT, 1, "100"); // cap=100，本次退款 100
        when(saleReturnMapper.selectById(RETURN_ID)).thenReturn(
                returnDo("100").setRefundPrice(new BigDecimal("100")));

        saleRefundService.executeSaleRefund(REFUND_ID);

        verify(saleReturnService).updateSaleReturnRefundFinished(RETURN_ID);
    }

    // ==================== 夹具 ====================

    /** 执行链路公共打桩：退货单（仅退款分支，cap=100）+ 退款单 + 收款单服务 */
    private void stubExecutePath(int currentStatus, int claimed, String refundPrice) {
        ErpSaleRefundDO current = refund(currentStatus, refundPrice);
        when(saleRefundMapper.selectById(REFUND_ID)).thenReturn(current);
        when(saleRefundMapper.updateStatusByStatusIn(anyLong(), any(), any())).thenReturn(claimed);
        when(saleReturnMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(returnDo("0"));
        when(saleReturnMapper.selectListByOrderId(ORDER_ID)).thenReturn(List.of(returnDo("0")));
        when(saleReturnMapper.selectById(RETURN_ID)).thenReturn(returnDo("0"));
        when(saleOutMapper.selectListByOrderId(ORDER_ID)).thenReturn(List.of(
                new ErpSaleOutDO().setOrderId(ORDER_ID).setReceiptPrice(new BigDecimal("200"))));
        when(saleRefundMapper.selectRefundPriceSumByReturnId(eq(RETURN_ID), any())).thenReturn(BigDecimal.ZERO);
        when(financeReceiptService.createFinanceReceipt(any(ErpFinanceReceiptSaveReqVO.class))).thenReturn(100L);
    }

    private ErpSaleRefundDO refund(int status, String price) {
        return new ErpSaleRefundDO().setId(REFUND_ID).setNo(REFUND_NO).setReturnId(RETURN_ID)
                .setReturnNo(RETURN_NO).setOrderId(ORDER_ID).setCustomerId(1L).setAccountId(2L)
                .setRefundPrice(new BigDecimal(price)).setStatus(status);
    }

    /** 退货单：仅退款分支，总价 100 → cap = min(订单已收 200 − 已退 0, 100) = 100 */
    private ErpSaleReturnDO returnDo(String refundPrice) {
        return new ErpSaleReturnDO().setId(RETURN_ID).setNo(RETURN_NO).setStatus(APPROVE)
                .setOrderId(ORDER_ID).setAfterSaleType(2).setClosed(false)
                .setGoodsFinished(true).setRefundFinished(false)
                .setTotalPrice(new BigDecimal("100")).setRefundPrice(new BigDecimal(refundPrice));
    }

}
