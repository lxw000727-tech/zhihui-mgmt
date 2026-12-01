package cn.iocoder.yudao.module.erp.service.raw;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order.ErpRawOrderConvertReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderConvertMapDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpCustomerDO;
import cn.iocoder.yudao.module.erp.dal.mysql.raw.ErpRawOrderConvertMapMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.raw.ErpRawOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.raw.ErpRawOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpCustomerMapper;
import cn.iocoder.yudao.module.erp.service.sale.ErpCustomerService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.RAW_ORDER_CREDIT_LIMIT_EXCEEDED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * C2 超信用拦截（阶段二）：NULL/未超/超额/幂等四组
 */
class ErpRawOrderCreditLimitTest extends BaseMockitoUnitTest {

    private static final Long CUSTOMER_ID = 9L;
    private static final Long RAW_ORDER_ID = 1L;
    private static final Long RAW_ITEM_ID = 11L;
    private static final String KEY = "K1";

    @InjectMocks
    private ErpRawOrderServiceImpl rawOrderService;

    @Mock
    private ErpRawOrderMapper rawOrderMapper;
    @Mock
    private ErpRawOrderItemMapper rawOrderItemMapper;
    @Mock
    private ErpRawOrderConvertMapMapper convertMapMapper;
    @Mock
    private ErpCustomerMapper customerMapper;
    @Mock
    private ErpCustomerService customerService;
    @Mock
    private ErpSaleOrderService saleOrderService;

    @Test
    @DisplayName("credit_limit=NULL：不控制，直接放行且不查已用")
    void testValidateCreditLimit_nullLimit_pass() {
        rawOrderService.validateCreditLimit(customer(null), new BigDecimal("1000.00"));

        verifyNoInteractions(rawOrderMapper);
    }

    @Test
    @DisplayName("未超额度：已用 500 + 本次 400 <= 1000，放行")
    void testValidateCreditLimit_underLimit_pass() {
        when(rawOrderMapper.selectConvertedSaleOrderTotalByCustomer(CUSTOMER_ID))
                .thenReturn(new BigDecimal("500.00"));

        rawOrderService.validateCreditLimit(customer(new BigDecimal("1000.00")), new BigDecimal("400.00"));
    }

    @Test
    @DisplayName("额度为 0：任何正金额转换都拦截")
    void testValidateCreditLimit_zeroLimit_block() {
        when(rawOrderMapper.selectConvertedSaleOrderTotalByCustomer(CUSTOMER_ID)).thenReturn(BigDecimal.ZERO);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> rawOrderService.validateCreditLimit(customer(BigDecimal.ZERO), new BigDecimal("0.01")));
        assertEquals(RAW_ORDER_CREDIT_LIMIT_EXCEEDED.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("超额：转换被拦截且不落任何数据（无幂等预留、无系统单）")
    void testConvert_overLimit_blockWithoutWrites() {
        when(convertMapMapper.selectByIdempotencyKey(KEY)).thenReturn(null);
        when(rawOrderMapper.selectById(RAW_ORDER_ID)).thenReturn(rawOrder());
        when(rawOrderItemMapper.selectListByRawOrderId(RAW_ORDER_ID)).thenReturn(List.of(rawItem()));
        // 已用 0；本次 100×10×1.13 = 1130 > 100
        when(customerMapper.selectByIdForUpdate(CUSTOMER_ID)).thenReturn(customer(new BigDecimal("100.00")));
        when(rawOrderMapper.selectConvertedSaleOrderTotalByCustomer(CUSTOMER_ID)).thenReturn(BigDecimal.ZERO);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> rawOrderService.convertRawOrder(convertReq()));

        assertEquals(RAW_ORDER_CREDIT_LIMIT_EXCEEDED.getCode(), ex.getCode());
        verify(convertMapMapper, never()).insert(any(ErpRawOrderConvertMapDO.class));
        verifyNoInteractions(saleOrderService);
    }

    @Test
    @DisplayName("幂等重放：返回首次系统单，不重复累计、不重复校验额度")
    void testConvert_idempotentReplay_noDoubleCount() {
        ErpRawOrderConvertMapDO first = ErpRawOrderConvertMapDO.builder()
                .saleOrderId(77L).idempotencyKey(KEY).convertedCount(BigDecimal.ZERO).build();
        when(convertMapMapper.selectByIdempotencyKey(KEY)).thenReturn(first);

        Long saleOrderId = rawOrderService.convertRawOrder(convertReq());

        assertEquals(77L, saleOrderId);
        verifyNoInteractions(customerMapper, rawOrderMapper, saleOrderService);
    }

    @Test
    @DisplayName("本次转换金额口径：Σ(单价×数量)+税额，再扣优惠率")
    void testCalculateConvertAmount() {
        assertEquals(new BigDecimal("1130.00"),
                rawOrderService.calculateConvertAmount(convertReq()));
        ErpRawOrderConvertReqVO discounted = convertReq();
        discounted.setDiscountPercent(new BigDecimal("10"));
        assertEquals(new BigDecimal("1017.00"),
                rawOrderService.calculateConvertAmount(discounted));
    }

    // ==================== helper ====================

    private ErpCustomerDO customer(BigDecimal creditLimit) {
        ErpCustomerDO customer = new ErpCustomerDO();
        customer.setId(CUSTOMER_ID);
        customer.setName("测试客户");
        customer.setCreditLimit(creditLimit);
        return customer;
    }

    private ErpRawOrderDO rawOrder() {
        ErpRawOrderDO order = new ErpRawOrderDO();
        order.setId(RAW_ORDER_ID);
        order.setCustomerId(CUSTOMER_ID);
        order.setCustomerNo("TEST-CREDIT-1");
        order.setDocType(1);
        order.setVersion(1);
        order.setStatus(0);
        return order;
    }

    private ErpRawOrderItemDO rawItem() {
        ErpRawOrderItemDO item = new ErpRawOrderItemDO();
        item.setId(RAW_ITEM_ID);
        item.setRawOrderId(RAW_ORDER_ID);
        item.setLineNo(1);
        item.setCustomerItemCode("TEST-CUST-A");
        item.setProductId(7218L);
        item.setQuantity(new BigDecimal("10"));
        item.setStatus(0);
        return item;
    }

    private ErpRawOrderConvertReqVO convertReq() {
        ErpRawOrderConvertReqVO reqVO = new ErpRawOrderConvertReqVO();
        reqVO.setRawOrderId(RAW_ORDER_ID);
        reqVO.setIdempotencyKey(KEY);
        reqVO.setOrderTime(LocalDateTime.now());
        reqVO.setDiscountPercent(BigDecimal.ZERO);
        ErpRawOrderConvertReqVO.Item item = new ErpRawOrderConvertReqVO.Item();
        item.setRawItemId(RAW_ITEM_ID);
        item.setQuantity(new BigDecimal("10"));
        item.setProductPrice(new BigDecimal("100.00"));
        item.setTaxPercent(new BigDecimal("13"));
        reqVO.setItems(Collections.singletonList(item));
        return reqVO;
    }

}