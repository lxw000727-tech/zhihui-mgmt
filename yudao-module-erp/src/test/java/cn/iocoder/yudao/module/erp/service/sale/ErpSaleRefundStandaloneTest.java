package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleRefundMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleReturnMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 独立退款：类型/回归校验 + 现金上限。 */
class ErpSaleRefundStandaloneTest extends BaseMockitoUnitTest {

    private static final Long ORDER_ID = 100L;

    @InjectMocks
    private ErpSaleRefundServiceImpl service;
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
    @Mock
    private ErpSaleOrderService saleOrderService;

    @BeforeEach
    void setUp() {
        ErpSaleOrderDO order = new ErpSaleOrderDO();
        order.setId(ORDER_ID); order.setNo("SO-T"); order.setCustomerId(6065L);
        lenient().when(saleOrderService.getSaleOrder(ORDER_ID)).thenReturn(order);
        ErpSaleOutDO out = new ErpSaleOutDO();
        out.setId(1L); out.setReceiptPrice(new BigDecimal("100"));
        lenient().when(saleOutMapper.selectListByOrderId(ORDER_ID)).thenReturn(List.of(out));
        lenient().when(saleReturnMapper.selectListByOrderId(ORDER_ID)).thenReturn(Collections.emptyList());
        lenient().when(noRedisDAO.generate(anyString())).thenReturn("TKD-STANDALONE-1");
        lenient().when(saleRefundMapper.selectByNo(anyString())).thenReturn(null);
        lenient().when(saleRefundMapper.insert(any(ErpSaleRefundDO.class))).thenAnswer(invocation -> {
            invocation.<ErpSaleRefundDO>getArgument(0).setId(9L); return 1;
        });
    }

    @Test
    @DisplayName("纯 type2：已收100、无已退、无占用 → 80 可建")
    void testPureStandaloneWithinCap() {
        when(saleRefundMapper.selectPendingRefundPriceSumByOrderId(ORDER_ID, null)).thenReturn(BigDecimal.ZERO);
        Long id = service.createSaleRefund(req(2, new BigDecimal("80")));
        assertEquals(9L, id);
        verify(saleRefundMapper).insert(argThat((ErpSaleRefundDO r) -> r.getRefundType() == 2 && r.getReturnId() == null));
    }

    @Test
    @DisplayName("纯 type2 + 占用60 → 可退40，建60被拒")
    void testStandalonePendingOccupied() {
        when(saleRefundMapper.selectPendingRefundPriceSumByOrderId(ORDER_ID, null)).thenReturn(new BigDecimal("60"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.createSaleRefund(req(2, new BigDecimal("60"))));
        assertEquals(SALE_REFUND_EXCEED_CAP.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("混合 type1 已退30 + type2 占用20 → 可退50，建60被拒")
    void testMixedReturnAndStandalone() {
        ErpSaleReturnDO ret = new ErpSaleReturnDO();
        ret.setId(1L); ret.setOrderId(ORDER_ID); ret.setRefundPrice(new BigDecimal("30"));
        when(saleReturnMapper.selectListByOrderId(ORDER_ID)).thenReturn(List.of(ret));
        when(saleRefundMapper.selectPendingRefundPriceSumByOrderId(ORDER_ID, null)).thenReturn(new BigDecimal("20"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.createSaleRefund(req(2, new BigDecimal("60"))));
        assertEquals(SALE_REFUND_EXCEED_CAP.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("类型组合非法：type1 无 returnId / type2 带 returnId / type2 无原因")
    void testTypeValidation() {
        ServiceException a = assertThrows(ServiceException.class, () -> service.createSaleRefund(req(1, BigDecimal.TEN)));
        assertEquals(SALE_REFUND_RETURN_REQUIRED.getCode(), a.getCode());

        ErpSaleRefundSaveReqVO withReturn = req(2, BigDecimal.TEN);
        withReturn.setReturnId(1L);
        ServiceException b = assertThrows(ServiceException.class, () -> service.createSaleRefund(withReturn));
        assertEquals(SALE_REFUND_STANDALONE_RETURN_FORBIDDEN.getCode(), b.getCode());

        ErpSaleRefundSaveReqVO noReason = req(2, BigDecimal.TEN);
        noReason.setReason("");
        ServiceException c = assertThrows(ServiceException.class, () -> service.createSaleRefund(noReason));
        assertEquals(SALE_REFUND_REASON_REQUIRED.getCode(), c.getCode());
    }

    private ErpSaleRefundSaveReqVO req(int type, BigDecimal price) {
        ErpSaleRefundSaveReqVO vo = new ErpSaleRefundSaveReqVO();
        vo.setRefundType(type);
        vo.setOrderId(ORDER_ID);
        vo.setRefundPrice(price);
        vo.setAccountId(1L);
        vo.setReason("多收款退回");
        return vo;
    }
}
