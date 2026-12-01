package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_TOTAL_PRICE_MISMATCH;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_RETURN_TOTAL_PRICE_MISMATCH;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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