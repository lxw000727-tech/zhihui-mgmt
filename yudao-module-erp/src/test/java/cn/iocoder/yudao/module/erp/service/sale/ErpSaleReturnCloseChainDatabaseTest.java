package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleReturnMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.stock.ErpStockRecordService;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.math.BigDecimal;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_RETURN_CLOSE_FAIL_UNFINISHED;
import static org.junit.jupiter.api.Assertions.*;

/**
 * D 期第三章·第四类：部分退款 → 人工确认 → 退货单可关闭（未确认时关闭被拒）
 *
 * 用真实 Service + mapper SQL（H2）。「部分退款」以 refundPrice < totalPrice 表达，
 * 「人工确认」以 refund_finished 置位表达——置位动作本身由
 * {@link ErpSaleRefundServiceImplL75Test} 的确认六组覆盖，本类只验证关闭链的两端。
 */
@Import({ErpSaleReturnServiceImpl.class})
@EnableTransactionManagement
class ErpSaleReturnCloseChainDatabaseTest extends BaseDbUnitTest {

    private static final long RETURN_ID_BASE = 0L;
    private static final Integer APPROVE = ErpAuditStatus.APPROVE.getStatus();

    @Resource
    private ErpSaleReturnService saleReturnService;
    @Resource
    private ErpSaleReturnMapper saleReturnMapper;

    @MockitoBean
    private ErpNoRedisDAO noRedisDAO;
    @MockitoBean
    private ErpProductService productService;
    @MockitoBean
    private ErpSaleOrderService saleOrderService;
    @MockitoBean
    private ErpAccountService accountService;
    @MockitoBean
    private ErpStockRecordService stockRecordService;
    @MockitoBean
    private AdminUserApi adminUserApi;

    @Test
    @DisplayName("部分退款未人工确认（refund_finished=0、已退 40 < 总价 100）→ 关闭被拒，错误码 SALE_RETURN_CLOSE_FAIL_UNFINISHED")
    void testClose_partialRefundNotConfirmed_rejected() {
        long returnId = givenReturn("100", "40", true, false);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> saleReturnService.closeSaleReturn(returnId));

        assertEquals(SALE_RETURN_CLOSE_FAIL_UNFINISHED.getCode(), ex.getCode()); // 1_020_203_012
        assertTrue(ex.getMessage().contains("退款"), ex.getMessage()); // 原因指明退款环节未完成
        assertNotEquals(Boolean.TRUE, saleReturnMapper.selectById(returnId).getClosed());
    }

    @Test
    @DisplayName("部分退款人工确认后（refund_finished=1）→ 关闭成功，closed=1 且 closed_time 落库")
    void testClose_afterManualConfirm_succeeds() {
        long returnId = givenReturn("100", "40", true, true);

        saleReturnService.closeSaleReturn(returnId);

        ErpSaleReturnDO closed = saleReturnMapper.selectById(returnId);
        assertEquals(Boolean.TRUE, closed.getClosed());
        assertNotNull(closed.getClosedTime());
        assertEquals(0, new BigDecimal("40").compareTo(closed.getRefundPrice())); // 已退金额不被关闭动作改写
    }

    @Test
    @DisplayName("回归：货物环节未完成时即便退款已收口也拒关（双条件缺一不可）")
    void testClose_goodsUnfinished_rejected() {
        long returnId = givenReturn("100", "40", false, true);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> saleReturnService.closeSaleReturn(returnId));

        assertEquals(SALE_RETURN_CLOSE_FAIL_UNFINISHED.getCode(), ex.getCode());
        assertTrue(ex.getMessage().contains("货物收退"), ex.getMessage());
    }

    // ==================== 夹具 ====================

    private long givenReturn(String totalPrice, String refundPrice, boolean goodsFinished, boolean refundFinished) {
        ErpSaleReturnDO saleReturn = new ErpSaleReturnDO()
                .setNo("XSTH-D-CLOSE-" + RETURN_ID_BASE + "-" + refundFinished + "-" + goodsFinished)
                .setStatus(APPROVE).setClosed(false)
                .setGoodsFinished(goodsFinished).setRefundFinished(refundFinished)
                .setTotalPrice(new BigDecimal(totalPrice)).setRefundPrice(new BigDecimal(refundPrice));
        saleReturnMapper.insert(saleReturn);
        return saleReturn.getId();
    }

}
