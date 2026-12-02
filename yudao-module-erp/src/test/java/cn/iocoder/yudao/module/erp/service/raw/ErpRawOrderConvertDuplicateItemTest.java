package cn.iocoder.yudao.module.erp.service.raw;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order.ErpRawOrderConvertReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderConvertMapDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpCustomerDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.mysql.raw.ErpRawOrderConvertMapMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.raw.ErpRawOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.raw.ErpRawOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpCustomerMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderItemMapper;
import cn.iocoder.yudao.module.erp.service.sale.ErpCustomerService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.RAW_ORDER_DUPLICATE_ITEM;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * L134：转换请求内重复原始行 → 整单拒绝且零落库；不同行多行转换正常
 */
class ErpRawOrderConvertDuplicateItemTest extends BaseMockitoUnitTest {

    private static final Long CUSTOMER_ID = 9L;
    private static final Long RAW_ORDER_ID = 1L;
    private static final String KEY = "L134-K1";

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
    @Mock
    private ErpSaleOrderItemMapper saleOrderItemMapper;

    @Test
    @DisplayName("请求内同一原始行重复 → 拒绝且零落库（无映射、无系统单）")
    void testDuplicateRawItemRejected() {
        when(convertMapMapper.selectByIdempotencyKey(KEY)).thenReturn(null);
        when(rawOrderMapper.selectById(RAW_ORDER_ID)).thenReturn(rawOrder());
        when(rawOrderItemMapper.selectListByRawOrderId(RAW_ORDER_ID)).thenReturn(List.of(rawItem(11L, 10)));

        ErpRawOrderConvertReqVO reqVO = convertReq(item(11L, 10), item(11L, 10));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> rawOrderService.convertRawOrder(reqVO));

        assertEquals(RAW_ORDER_DUPLICATE_ITEM.getCode(), ex.getCode());
        verify(convertMapMapper, never()).insert(any(ErpRawOrderConvertMapDO.class));
        verifyNoInteractions(saleOrderService, customerMapper);
    }

    @Test
    @DisplayName("不同原始行多行转换 → 正常生成一张系统单")
    void testDifferentRawItemsAllowed() {
        when(convertMapMapper.selectByIdempotencyKey(KEY)).thenReturn(null);
        when(rawOrderMapper.selectById(RAW_ORDER_ID)).thenReturn(rawOrder());
        when(rawOrderItemMapper.selectListByRawOrderId(RAW_ORDER_ID))
                .thenReturn(List.of(rawItem(11L, 10), rawItem(12L, 10)));
        when(customerMapper.selectByIdForUpdate(CUSTOMER_ID)).thenReturn(customer());
        when(convertMapMapper.insert(any(ErpRawOrderConvertMapDO.class))).thenReturn(1);
        when(rawOrderItemMapper.lockForConvert(eq(11L), any())).thenReturn(1);
        when(rawOrderItemMapper.lockForConvert(eq(12L), any())).thenReturn(1);
        when(saleOrderService.createSaleOrder(any())).thenReturn(100L);
        when(saleOrderItemMapper.selectListByOrderId(100L)).thenReturn(List.of(
                saleItem(11L, 201L), saleItem(12L, 202L)));
        when(rawOrderItemMapper.selectById(11L)).thenReturn(rawItem(11L, 10));
        when(rawOrderItemMapper.selectById(12L)).thenReturn(rawItem(12L, 10));
        when(rawOrderItemMapper.sumConvertedByRawItemId(anyLong())).thenReturn(new BigDecimal("5"));

        Long saleOrderId = rawOrderService.convertRawOrder(convertReq(item(11L, 5), item(12L, 5)));

        assertEquals(100L, saleOrderId);
        verify(saleOrderService).createSaleOrder(any());
    }

    // ==================== 夹具 ====================

    private ErpRawOrderDO rawOrder() {
        ErpRawOrderDO order = new ErpRawOrderDO();
        order.setId(RAW_ORDER_ID);
        order.setCustomerId(CUSTOMER_ID);
        order.setCustomerNo("TEST-NEXT-L134");
        order.setDocType(1);
        order.setVersion(1);
        order.setStatus(0);
        return order;
    }

    private ErpCustomerDO customer() {
        ErpCustomerDO customer = new ErpCustomerDO();
        customer.setId(CUSTOMER_ID);
        customer.setName("测试客户");
        customer.setCreditLimit(null);
        return customer;
    }

    private ErpRawOrderItemDO rawItem(Long id, int quantity) {
        ErpRawOrderItemDO item = new ErpRawOrderItemDO();
        item.setId(id);
        item.setRawOrderId(RAW_ORDER_ID);
        item.setLineNo(id.intValue());
        item.setCustomerItemCode("TEST-CUST-" + id);
        item.setProductId(7218L);
        item.setQuantity(new BigDecimal(quantity));
        item.setStatus(0);
        return item;
    }

    private ErpSaleOrderItemDO saleItem(Long sourceItemId, Long id) {
        ErpSaleOrderItemDO item = new ErpSaleOrderItemDO();
        item.setId(id);
        item.setSourceItemId(sourceItemId);
        return item;
    }

    private ErpRawOrderConvertReqVO.Item item(Long rawItemId, int quantity) {
        ErpRawOrderConvertReqVO.Item item = new ErpRawOrderConvertReqVO.Item();
        item.setRawItemId(rawItemId);
        item.setQuantity(new BigDecimal(quantity));
        item.setProductPrice(new BigDecimal("100.00"));
        item.setTaxPercent(new BigDecimal("13"));
        return item;
    }

    private ErpRawOrderConvertReqVO convertReq(ErpRawOrderConvertReqVO.Item... items) {
        ErpRawOrderConvertReqVO reqVO = new ErpRawOrderConvertReqVO();
        reqVO.setRawOrderId(RAW_ORDER_ID);
        reqVO.setIdempotencyKey(KEY);
        reqVO.setOrderTime(LocalDateTime.now());
        reqVO.setDiscountPercent(BigDecimal.ZERO);
        reqVO.setItems(List.of(items));
        return reqVO;
    }

}