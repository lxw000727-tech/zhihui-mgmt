package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.api.mes.ErpSaleReturnReceivedCapProvider;
import cn.iocoder.yudao.module.erp.controller.admin.product.vo.product.ErpProductRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnRefundFinishPreviewRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnItemDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleRefundMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleReturnItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleReturnMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.finance.ErpFinanceReceiptService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.sale.bo.ErpSaleRefundCapSummaryBO;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

/**
 * L119：销售退货列表 cap 口径字段（批量）——与退款收口预览同一公式
 *
 * 用真实 Service + mapper SQL（H2），MES 实收合格数由 Provider mock 给定。
 * 验收期望取自真实数据口径：15026 → 620/620/0；XSTH20261201000001（仅退款）→ 500/300/200。
 */
@Import({ErpSaleRefundServiceImpl.class})
class ErpSaleRefundCapSummaryDatabaseTest extends BaseDbUnitTest {

    private static final long PRODUCT_ID = 501L;
    private static final long ORDER_ID = 15055L;
    private static final long ORDER_ID_REFUND_ONLY = 15057L;
    private static final String BAR_CODE = "TP-501";
    private static final String RETURN_NO_TYPE1 = "XSTH20261130000002";
    private static final String RETURN_NO_TYPE2 = "XSTH20261201000001";
    private static final Integer APPROVE = ErpAuditStatus.APPROVE.getStatus();

    @Resource
    private ErpSaleRefundService saleRefundService;
    @Resource
    private ErpSaleReturnMapper saleReturnMapper;
    @Resource
    private ErpSaleReturnItemMapper saleReturnItemMapper;
    @Resource
    private ErpSaleRefundMapper saleRefundMapper;
    @Resource
    private ErpSaleOutMapper saleOutMapper;

    @MockitoBean
    private ErpSaleOrderService saleOrderService;
    @MockitoBean
    private ErpSaleReturnReceivedCapProvider receivedCapProvider;
    @MockitoBean
    private ErpSaleReturnService saleReturnService;
    @MockitoBean
    private ErpProductService productService;
    @MockitoBean
    private ErpFinanceReceiptService financeReceiptService;
    @MockitoBean
    private ErpNoRedisDAO noRedisDAO;
    @MockitoBean
    private ErpAccountService accountService;

    @BeforeEach
    void setUp() {
        // 批量退货行：直接走真实 mapper（mock 委托），保证与生产一致的 IN 查询
        when(saleReturnService.getSaleReturnItemListByReturnIds(anyCollection())).thenAnswer(invocation ->
                saleReturnItemMapper.selectListByReturnIds(invocation.getArgument(0)));
        when(saleReturnService.getSaleReturnItemListByReturnId(any())).thenAnswer(invocation ->
                saleReturnItemMapper.selectListByReturnId(invocation.getArgument(0)));
        when(productService.getProductVOList(anyCollection())).thenReturn(List.of(
                new ErpProductRespVO().setId(PRODUCT_ID).setBarCode(BAR_CODE).setName("测试物料")));
        // 单条预览路径按逐产品取条码，同样给出条码，保证与批量路径口径一致
        when(productService.getProduct(PRODUCT_ID)).thenReturn(
                new ErpProductDO().setId(PRODUCT_ID).setBarCode(BAR_CODE).setName("测试物料"));
    }

    @Test
    @DisplayName("15026 口径：退货退款，MES 实收 10 × 单价 62 → 620/620/0")
    void testType1_capFromMesReceivedQuantity() {
        long returnId = givenType1Return(RETURN_NO_TYPE1, ORDER_ID, "700.6", "620", "10", "62", "620");
        givenMesReceived(Map.of(RETURN_NO_TYPE1, Map.of(BAR_CODE, new BigDecimal("10"))));

        Map<Long, ErpSaleRefundCapSummaryBO> result = saleRefundService.getSaleRefundCapSummaryMap(List.of(returnId));

        ErpSaleRefundCapSummaryBO bo = result.get(returnId);
        assertNotNull(bo, "计算成功必须出现在结果中");
        assertMoney("620", bo.getCapAmount());
        assertMoney("620", bo.getRefundedPrice());
        assertMoney("0", bo.getRemainingAmount());
    }

    @Test
    @DisplayName("XSTH20261201000001 口径：仅退款，min(总价 600, 已收 800 − 已退 300) → 500/300/200")
    void testType2_capFromOrderReceivedMinusRefunded() {
        long returnId = givenType2Return(RETURN_NO_TYPE2, ORDER_ID_REFUND_ONLY, "600", "300", "300");
        saleOutMapper.insert(new ErpSaleOutDO().setNo("XSCK-T2").setStatus(APPROVE)
                .setOrderId(ORDER_ID_REFUND_ONLY).setTotalPrice(new BigDecimal("800"))
                .setReceiptPrice(new BigDecimal("800")).setTotalCount(BigDecimal.ONE));

        Map<Long, ErpSaleRefundCapSummaryBO> result = saleRefundService.getSaleRefundCapSummaryMap(List.of(returnId));

        ErpSaleRefundCapSummaryBO bo = result.get(returnId);
        assertNotNull(bo);
        assertMoney("500", bo.getCapAmount());
        assertMoney("300", bo.getRefundedPrice());
        assertMoney("200", bo.getRemainingAmount());
    }

    @Test
    @DisplayName("与预览接口同口径：同一组数据，批量结果与单条预览逐项相等")
    void testConsistentWithPreview() {
        long t1 = givenType1Return(RETURN_NO_TYPE1, ORDER_ID, "700.6", "620", "10", "62", "620");
        long t2 = givenType2Return(RETURN_NO_TYPE2, ORDER_ID_REFUND_ONLY, "600", "300", "300");
        saleOutMapper.insert(new ErpSaleOutDO().setNo("XSCK-T3").setStatus(APPROVE)
                .setOrderId(ORDER_ID_REFUND_ONLY).setTotalPrice(new BigDecimal("800"))
                .setReceiptPrice(new BigDecimal("800")).setTotalCount(BigDecimal.ONE));
        Map<String, Map<String, BigDecimal>> mes = Map.of(RETURN_NO_TYPE1, Map.of(BAR_CODE, new BigDecimal("10")));
        givenMesReceived(mes);
        when(receivedCapProvider.getReceivedQualifiedQuantityMap(RETURN_NO_TYPE1)).thenReturn(mes.get(RETURN_NO_TYPE1));

        Map<Long, ErpSaleRefundCapSummaryBO> batch = saleRefundService.getSaleRefundCapSummaryMap(List.of(t1, t2));
        for (long id : List.of(t1, t2)) {
            ErpSaleReturnRefundFinishPreviewRespVO preview = saleRefundService.getSaleRefundFinishPreview(id);
            assertMoney(preview.getCapAmount().toPlainString(), batch.get(id).getCapAmount());
            assertMoney(preview.getRefundedPrice().toPlainString(), batch.get(id).getRefundedPrice());
            assertMoney(preview.getRemainingAmount().toPlainString(), batch.get(id).getRemainingAmount());
        }
    }

    @Test
    @DisplayName("无 N+1：多张退货退款单，MES 批量方法只调 1 次，逐单方法 0 次")
    void testNoPerRowMesCalls() {
        long a = givenType1Return("XSTH-A", 1001L, "100", "0", "10", "10", "0");
        long b = givenType1Return("XSTH-B", 1002L, "100", "0", "10", "10", "0");
        long c = givenType1Return("XSTH-C", 1003L, "100", "0", "10", "10", "0");
        givenMesReceived(Map.of("XSTH-A", Map.of(BAR_CODE, BigDecimal.TEN),
                "XSTH-B", Map.of(BAR_CODE, BigDecimal.TEN), "XSTH-C", Map.of(BAR_CODE, BigDecimal.TEN)));

        Map<Long, ErpSaleRefundCapSummaryBO> result = saleRefundService.getSaleRefundCapSummaryMap(List.of(a, b, c));

        assertEquals(3, result.size());
        verify(receivedCapProvider, times(1)).getReceivedQualifiedQuantityMapByReturnNos(argThat(nos -> nos.size() == 3));
        verify(receivedCapProvider, never()).getReceivedQualifiedQuantityMap(any());
        verify(saleReturnService, times(1)).getSaleReturnItemListByReturnIds(anyCollection());
    }

    @Test
    @DisplayName("MES 批量调用失败：不抛异常、不冒充 0，结果为空（调用方三字段留空）")
    void testMesFailure_leavesEmptyInsteadOfZero() {
        long returnId = givenType1Return(RETURN_NO_TYPE1, ORDER_ID, "700.6", "620", "10", "62", "620");
        when(receivedCapProvider.getReceivedQualifiedQuantityMapByReturnNos(anyCollection()))
                .thenThrow(new RuntimeException("mes down"));

        Map<Long, ErpSaleRefundCapSummaryBO> result = assertDoesNotThrow(
                () -> saleRefundService.getSaleRefundCapSummaryMap(List.of(returnId)));

        assertTrue(result.isEmpty());
        assertFalse(result.containsKey(returnId), "失败单据不得以 0 冒充出现");
    }

    // ==================== 夹具 ====================

    private void givenMesReceived(Map<String, Map<String, BigDecimal>> mes) {
        when(receivedCapProvider.getReceivedQualifiedQuantityMapByReturnNos(anyCollection())).thenReturn(mes);
    }

    private long givenType1Return(String no, long orderId, String totalPrice, String refundPrice,
                                  String count, String unitPrice, String refundOrderPrice) {
        long returnId = insertReturn(no, orderId, 1, totalPrice, refundPrice);
        saleReturnItemMapper.insert(new ErpSaleReturnItemDO().setReturnId(returnId)
                .setProductId(PRODUCT_ID).setWarehouseId(1L).setProductUnitId(1L)
                .setCount(new BigDecimal(count)).setProductPrice(new BigDecimal(unitPrice)));
        insertRefundOrder(returnId, no, orderId, refundOrderPrice);
        return returnId;
    }

    private long givenType2Return(String no, long orderId, String totalPrice, String refundPrice, String refundOrderPrice) {
        long returnId = insertReturn(no, orderId, 2, totalPrice, refundPrice);
        insertRefundOrder(returnId, no, orderId, refundOrderPrice);
        return returnId;
    }

    private long insertReturn(String no, long orderId, int afterSaleType, String totalPrice, String refundPrice) {
        ErpSaleReturnDO saleReturn = new ErpSaleReturnDO().setNo(no).setStatus(APPROVE).setOrderId(orderId)
                .setAfterSaleType(afterSaleType).setTotalCount(BigDecimal.TEN)
                .setTotalPrice(new BigDecimal(totalPrice)).setRefundPrice(new BigDecimal(refundPrice))
                .setGoodsFinished(true).setRefundFinished(true).setClosed(false);
        saleReturnMapper.insert(saleReturn);
        return saleReturn.getId();
    }

    private void insertRefundOrder(long returnId, String returnNo, long orderId, String refundPrice) {
        saleRefundMapper.insert(new ErpSaleRefundDO().setNo("TK-" + returnNo).setReturnId(returnId).setReturnNo(returnNo)
                .setOrderId(orderId).setRefundPrice(new BigDecimal(refundPrice)).setStatus(ErpSaleRefundDO.STATUS_SUCCESS));
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

}
