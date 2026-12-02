package cn.iocoder.yudao.module.erp.service.purchase;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.PURCHASE_ORDER_IN_COUNT_UNDERFLOW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * L137：在途增量参数绑定 + 负增量下限守卫
 */
@Import({ErpPurchaseOrderServiceImpl.class})
@EnableTransactionManagement
class ErpPurchaseOrderInCountGuardTest extends BaseDbUnitTest {

    @Resource
    private ErpPurchaseOrderService purchaseOrderService;
    @Resource
    private ErpPurchaseOrderMapper purchaseOrderMapper;
    @Resource
    private ErpPurchaseOrderItemMapper purchaseOrderItemMapper;

    @MockitoBean
    private ErpNoRedisDAO noRedisDAO;
    @MockitoBean
    private ErpProductService productService;
    @MockitoBean
    @SuppressWarnings("unused")
    private cn.iocoder.yudao.module.erp.service.purchase.ErpSupplierService supplierService;
    @MockitoBean
    private ErpAccountService accountService;

    private Long orderId;
    private Long itemId;

    @BeforeEach
    void setUp() {
        ErpPurchaseOrderDO order = ErpPurchaseOrderDO.builder()
                .no("L137-TEST").status(20).supplierId(701L).orderTime(LocalDateTime.now())
                .totalCount(new BigDecimal("10")).totalPrice(new BigDecimal("100"))
                .inCount(new BigDecimal("5")).build();
        purchaseOrderMapper.insert(order);
        orderId = order.getId();
        ErpPurchaseOrderItemDO item = ErpPurchaseOrderItemDO.builder()
                .orderId(orderId).productId(501L).productUnitId(601L)
                .count(new BigDecimal("10")).productPrice(new BigDecimal("10"))
                .inCount(new BigDecimal("5")).build();
        purchaseOrderItemMapper.insert(item);
        itemId = item.getId();
    }

    @Test
    @DisplayName("负增量超过现值：SQL 守卫 0 行，库内计数不变")
    void testDecreaseOverflowGuard() {
        int updated = purchaseOrderItemMapper.updateInCountDelta(itemId, new BigDecimal("-10"));

        assertEquals(0, updated);
        assertEquals(0, purchaseOrderItemMapper.selectById(itemId).getInCount().compareTo(new BigDecimal("5")));
    }

    @Test
    @DisplayName("负增量边界与正增量：恰好扣到 0 成功，再扣拒绝，正增量恢复")
    void testDecreaseBoundaryAndIncrease() {
        assertEquals(1, purchaseOrderItemMapper.updateInCountDelta(itemId, new BigDecimal("-5")));
        assertEquals(0, purchaseOrderItemMapper.selectById(itemId).getInCount().compareTo(BigDecimal.ZERO));

        assertEquals(0, purchaseOrderItemMapper.updateInCountDelta(itemId, new BigDecimal("-1")));
        assertEquals(0, purchaseOrderItemMapper.selectById(itemId).getInCount().compareTo(BigDecimal.ZERO));

        assertEquals(1, purchaseOrderItemMapper.updateInCountDelta(itemId, new BigDecimal("3")));
        assertEquals(0, purchaseOrderItemMapper.selectById(itemId).getInCount().compareTo(new BigDecimal("3")));
    }

    @Test
    @DisplayName("Service 层：过量负增量抛业务错误，且订单行/头计数均不落库")
    void testServiceUnderflowRejected() {
        ServiceException ex = assertThrows(ServiceException.class, () -> purchaseOrderService.updatePurchaseOrderInCount(
                orderId, Map.of(itemId, new BigDecimal("-6"))));

        assertEquals(PURCHASE_ORDER_IN_COUNT_UNDERFLOW.getCode(), ex.getCode());
        assertEquals(0, purchaseOrderItemMapper.selectById(itemId).getInCount().compareTo(new BigDecimal("5")));
        assertEquals(0, purchaseOrderMapper.selectById(orderId).getInCount().compareTo(new BigDecimal("5")));
    }

}