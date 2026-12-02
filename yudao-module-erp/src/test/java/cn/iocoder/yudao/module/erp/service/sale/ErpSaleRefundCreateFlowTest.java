package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleRefundMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleReturnMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.ACCOUNT_NOT_EXISTS;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_REFUND_RETURN_CLOSED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 阶段四 L76/L81：退款单建单（账户校验、关闭拦截、主路径）
 */
class ErpSaleRefundCreateFlowTest extends BaseMockitoUnitTest {

    private static final Long RETURN_ID = 1L;
    private static final Long ACCOUNT_ID = 9007L;
    private static final Long ORDER_ID = 100L;

    @InjectMocks
    private ErpSaleRefundServiceImpl refundService;

    @Mock
    private ErpSaleRefundMapper saleRefundMapper;
    @Mock
    private ErpSaleReturnMapper saleReturnMapper;
    @Mock
    private ErpSaleOutMapper saleOutMapper;
    @Mock
    private ErpNoRedisDAO noRedisDAO;
    @Mock
    private ErpAccountService accountService;

    @Test
    @DisplayName("L76：非法结算账户 → 1030600000，且不触碰退货/退款表")
    void testCreate_invalidAccount() {
        doThrow(new ServiceException(ACCOUNT_NOT_EXISTS)).when(accountService).validateAccount(999L);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> refundService.createSaleRefund(req(999L)));

        assertEquals(ACCOUNT_NOT_EXISTS.getCode(), ex.getCode());
        verifyNoInteractions(saleReturnMapper, saleRefundMapper);
    }

    @Test
    @DisplayName("已关闭退货单 → SALE_REFUND_RETURN_CLOSED，不落退款单")
    void testCreate_closedReturnBlocked() {
        when(saleReturnMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(saleReturn(true));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> refundService.createSaleRefund(req(ACCOUNT_ID)));

        assertEquals(SALE_REFUND_RETURN_CLOSED.getCode(), ex.getCode());
        verify(saleRefundMapper, org.mockito.Mockito.never()).insert(any(ErpSaleRefundDO.class));
    }

    @Test
    @DisplayName("主路径：仅退款退货单按 cap 校验通过 → 插入待退款单（status=0）")
    void testCreate_success() {
        when(saleReturnMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(saleReturn(false));
        // 仅退款 cap = min(退货总价 100, 订单已收 200 - 已退 0) = 100
        ErpSaleOutDO out = new ErpSaleOutDO();
        out.setId(1L);
        out.setReceiptPrice(new BigDecimal("200"));
        when(saleOutMapper.selectListByOrderId(ORDER_ID)).thenReturn(List.of(out));
        when(saleReturnMapper.selectListByOrderId(ORDER_ID)).thenReturn(Collections.emptyList());
        when(saleRefundMapper.selectRefundPriceSumByReturnId(RETURN_ID, null)).thenReturn(BigDecimal.ZERO);
        when(noRedisDAO.generate(anyString())).thenReturn("TKD20261202TEST01");
        when(saleRefundMapper.selectByNo("TKD20261202TEST01")).thenReturn(null);
        doAnswer(invocation -> {
            invocation.<ErpSaleRefundDO>getArgument(0).setId(999L);
            return 1;
        }).when(saleRefundMapper).insert(any(ErpSaleRefundDO.class));

        Long id = refundService.createSaleRefund(req(ACCOUNT_ID));

        assertEquals(999L, id);
        ArgumentCaptor<ErpSaleRefundDO> captor = ArgumentCaptor.forClass(ErpSaleRefundDO.class);
        verify(saleRefundMapper).insert(captor.capture());
        ErpSaleRefundDO inserted = captor.getValue();
        assertEquals(ErpSaleRefundDO.STATUS_WAIT, inserted.getStatus());
        assertEquals(0, inserted.getRefundPrice().compareTo(new BigDecimal("10")));
        assertEquals(RETURN_ID, inserted.getReturnId());
        assertEquals(6065L, inserted.getCustomerId());
    }

    // ==================== 夹具 ====================

    private ErpSaleRefundSaveReqVO req(Long accountId) {
        ErpSaleRefundSaveReqVO reqVO = new ErpSaleRefundSaveReqVO();
        reqVO.setReturnId(RETURN_ID);
        reqVO.setRefundPrice(new BigDecimal("10"));
        reqVO.setAccountId(accountId);
        reqVO.setRemark("TEST-MARATHON-20261202");
        return reqVO;
    }

    private ErpSaleReturnDO saleReturn(boolean closed) {
        ErpSaleReturnDO saleReturn = new ErpSaleReturnDO();
        saleReturn.setId(RETURN_ID);
        saleReturn.setNo("XSTH20261202TEST01");
        saleReturn.setStatus(20); // 已审核
        saleReturn.setClosed(closed);
        saleReturn.setRefundFinished(false);
        saleReturn.setAfterSaleType(2); // 仅退款
        saleReturn.setOrderId(ORDER_ID);
        saleReturn.setCustomerId(6065L);
        saleReturn.setTotalPrice(new BigDecimal("100"));
        saleReturn.setRefundPrice(BigDecimal.ZERO);
        return saleReturn;
    }

}