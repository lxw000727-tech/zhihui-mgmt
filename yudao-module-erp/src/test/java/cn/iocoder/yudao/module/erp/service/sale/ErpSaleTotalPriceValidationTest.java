package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderSaveReqVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_AMOUNT_NEGATIVE;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_TOTAL_PRICE_MISMATCH;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_RETURN_TOTAL_PRICE_MISMATCH;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * E2/L118 建单总额一致性校验：表头 totalPrice vs 明细合计（容差 0.01）
 */
class ErpSaleTotalPriceValidationTest extends BaseMockitoUnitTest {

    // ==================== 销售订单 ====================

    @Test
    @DisplayName("销售订单：表头为空不校验（兼容旧调用方）")
    void testSaleOrder_headerNull() {
        assertDoesNotThrow(() -> ErpSaleOrderServiceImpl.validateHeaderTotalPrice(null, new BigDecimal("169.50")));
    }

    @Test
    @DisplayName("销售订单：表头与明细一致 → 通过")
    void testSaleOrder_consistent() {
        assertDoesNotThrow(() -> ErpSaleOrderServiceImpl.validateHeaderTotalPrice(
                new BigDecimal("169.50"), new BigDecimal("169.50")));
    }

    @Test
    @DisplayName("销售订单：差异恰为 0.01 → 容差内通过")
    void testSaleOrder_toleranceInclusive() {
        assertDoesNotThrow(() -> ErpSaleOrderServiceImpl.validateHeaderTotalPrice(
                new BigDecimal("169.51"), new BigDecimal("169.50")));
    }

    @Test
    @DisplayName("销售订单：差异 0.02 → 拦截 SALE_ORDER_TOTAL_PRICE_MISMATCH")
    void testSaleOrder_mismatch() {
        ServiceException ex = assertThrows(ServiceException.class, () -> ErpSaleOrderServiceImpl.validateHeaderTotalPrice(
                new BigDecimal("169.52"), new BigDecimal("169.50")));
        assertEquals(SALE_ORDER_TOTAL_PRICE_MISMATCH.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("销售订单：历史 15026 的 700.60 只是对照值，不参与建单校验（不一致仍拦截）")
    void testSaleOrder_historical700_60StillBlockedOnNewCreate() {
        ServiceException ex = assertThrows(ServiceException.class, () -> ErpSaleOrderServiceImpl.validateHeaderTotalPrice(
                new BigDecimal("700.60"), new BigDecimal("678.00")));
        assertEquals(SALE_ORDER_TOTAL_PRICE_MISMATCH.getCode(), ex.getCode());
    }

    // ==================== L164 金额非负 ====================

    @Test
    @DisplayName("L164 销售订单：优惠率为负 → SALE_ORDER_AMOUNT_NEGATIVE")
    void testSaleOrder_negativeDiscount() {
        ErpSaleOrderSaveReqVO reqVO = new ErpSaleOrderSaveReqVO();
        reqVO.setDiscountPercent(new BigDecimal("-1"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> ErpSaleOrderServiceImpl.validateSaleOrderAmounts(reqVO));
        assertEquals(SALE_ORDER_AMOUNT_NEGATIVE.getCode(), ex.getCode());
        assertTrue(ex.getMessage().contains("优惠率"));
    }

    @Test
    @DisplayName("L164 销售订单：明细单价为负 → SALE_ORDER_AMOUNT_NEGATIVE")
    void testSaleOrder_negativeItemPrice() {
        ErpSaleOrderSaveReqVO reqVO = new ErpSaleOrderSaveReqVO();
        ErpSaleOrderSaveReqVO.Item item = new ErpSaleOrderSaveReqVO.Item();
        item.setProductPrice(new BigDecimal("-0.01"));
        reqVO.setItems(List.of(item));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> ErpSaleOrderServiceImpl.validateSaleOrderAmounts(reqVO));
        assertEquals(SALE_ORDER_AMOUNT_NEGATIVE.getCode(), ex.getCode());
        assertTrue(ex.getMessage().contains("产品单价"));
    }

    @Test
    @DisplayName("L164 销售订单：零/空金额通过，不误伤")
    void testSaleOrder_zeroAmountsPass() {
        ErpSaleOrderSaveReqVO reqVO = new ErpSaleOrderSaveReqVO();
        reqVO.setDiscountPercent(BigDecimal.ZERO);
        reqVO.setDepositPrice(BigDecimal.ZERO);
        ErpSaleOrderSaveReqVO.Item item = new ErpSaleOrderSaveReqVO.Item();
        item.setProductPrice(BigDecimal.ZERO);
        item.setTaxPercent(BigDecimal.ZERO);
        reqVO.setItems(List.of(item));
        assertDoesNotThrow(() -> ErpSaleOrderServiceImpl.validateSaleOrderAmounts(reqVO));
    }

    // ==================== 销售退货 ====================

    @Test
    @DisplayName("销售退货：表头为空不校验")
    void testSaleReturn_headerNull() {
        assertDoesNotThrow(() -> ErpSaleReturnServiceImpl.validateHeaderTotalPrice(null, new BigDecimal("33.90")));
    }

    @Test
    @DisplayName("销售退货：表头与明细一致 → 通过")
    void testSaleReturn_consistent() {
        assertDoesNotThrow(() -> ErpSaleReturnServiceImpl.validateHeaderTotalPrice(
                new BigDecimal("33.90"), new BigDecimal("33.90")));
    }

    @Test
    @DisplayName("销售退货：差异 0.01 → 容差内通过")
    void testSaleReturn_toleranceInclusive() {
        assertDoesNotThrow(() -> ErpSaleReturnServiceImpl.validateHeaderTotalPrice(
                new BigDecimal("33.89"), new BigDecimal("33.90")));
    }

    @Test
    @DisplayName("销售退货：差异 0.02 → 拦截 SALE_RETURN_TOTAL_PRICE_MISMATCH")
    void testSaleReturn_mismatch() {
        ServiceException ex = assertThrows(ServiceException.class, () -> ErpSaleReturnServiceImpl.validateHeaderTotalPrice(
                new BigDecimal("33.88"), new BigDecimal("33.90")));
        assertEquals(SALE_RETURN_TOTAL_PRICE_MISMATCH.getCode(), ex.getCode());
    }
}