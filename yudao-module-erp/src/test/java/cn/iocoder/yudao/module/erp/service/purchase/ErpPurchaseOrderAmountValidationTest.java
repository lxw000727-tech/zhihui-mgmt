package cn.iocoder.yudao.module.erp.service.purchase;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order.ErpPurchaseOrderSaveReqVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.PURCHASE_ORDER_AMOUNT_NEGATIVE;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L164：采购订单金额字段非负
 */
class ErpPurchaseOrderAmountValidationTest extends BaseMockitoUnitTest {

    @Test
    @DisplayName("定金为负 → PURCHASE_ORDER_AMOUNT_NEGATIVE")
    void testNegativeDeposit() {
        ErpPurchaseOrderSaveReqVO reqVO = new ErpPurchaseOrderSaveReqVO();
        reqVO.setDepositPrice(new BigDecimal("-1"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> ErpPurchaseOrderServiceImpl.validatePurchaseOrderAmounts(reqVO));
        assertEquals(PURCHASE_ORDER_AMOUNT_NEGATIVE.getCode(), ex.getCode());
        assertTrue(ex.getMessage().contains("定金金额"));
    }

    @Test
    @DisplayName("明细税率为负 → PURCHASE_ORDER_AMOUNT_NEGATIVE")
    void testNegativeItemTax() {
        ErpPurchaseOrderSaveReqVO reqVO = new ErpPurchaseOrderSaveReqVO();
        ErpPurchaseOrderSaveReqVO.Item item = new ErpPurchaseOrderSaveReqVO.Item();
        item.setTaxPercent(new BigDecimal("-0.01"));
        reqVO.setItems(List.of(item));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> ErpPurchaseOrderServiceImpl.validatePurchaseOrderAmounts(reqVO));
        assertEquals(PURCHASE_ORDER_AMOUNT_NEGATIVE.getCode(), ex.getCode());
        assertTrue(ex.getMessage().contains("税率"));
    }

    @Test
    @DisplayName("零/空金额通过，不误伤")
    void testZeroAmountsPass() {
        ErpPurchaseOrderSaveReqVO reqVO = new ErpPurchaseOrderSaveReqVO();
        reqVO.setDiscountPercent(BigDecimal.ZERO);
        reqVO.setDepositPrice(BigDecimal.ZERO);
        ErpPurchaseOrderSaveReqVO.Item item = new ErpPurchaseOrderSaveReqVO.Item();
        item.setProductPrice(BigDecimal.ZERO);
        item.setTaxPercent(BigDecimal.ZERO);
        reqVO.setItems(List.of(item));
        assertDoesNotThrow(() -> ErpPurchaseOrderServiceImpl.validatePurchaseOrderAmounts(reqVO));
    }
}