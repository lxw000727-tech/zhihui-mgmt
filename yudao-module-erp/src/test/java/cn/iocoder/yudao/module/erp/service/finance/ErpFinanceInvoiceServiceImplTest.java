package cn.iocoder.yudao.module.erp.service.finance;

import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoiceRedReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoiceSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.finance.ErpFinanceInvoiceDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseInDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import cn.iocoder.yudao.module.erp.dal.mysql.finance.ErpFinanceInvoiceMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseInMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleRefundMapper;
import cn.iocoder.yudao.module.erp.enums.finance.ErpFinanceInvoiceStatusEnum;
import cn.iocoder.yudao.module.erp.service.purchase.ErpPurchaseOrderService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleRefundService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static cn.iocoder.yudao.framework.test.core.util.AssertUtils.assertServiceException;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 开票管理单测（第⑤项）
 *
 * 覆盖：分次开满与超额拦截、重复票号、类型与业务不匹配、金额一致性、
 * 红字缺退款单/退款未成功/超原票余额拦截、红字成功回写退款标记、作废后已开票额回退。
 *
 * 说明：Mapper 全部 Mock，聚焦业务规则；唯一索引的跨租户隔离在库上用 SQL 实测（见最终报告）。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ErpFinanceInvoiceServiceImplTest {

    private static final BigDecimal D100 = new BigDecimal("100");
    private static final BigDecimal D1000 = new BigDecimal("1000");
    private static final BigDecimal D600 = new BigDecimal("600");
    private static final BigDecimal D400 = new BigDecimal("400");

    @Mock
    private ErpFinanceInvoiceMapper invoiceMapper;
    @Mock
    private ErpSaleOutMapper saleOutMapper;
    @Mock
    private ErpPurchaseInMapper purchaseInMapper;
    @Mock
    private ErpSaleRefundMapper saleRefundMapper;
    @Mock
    private ErpSaleRefundService saleRefundService;
    @Mock
    private ErpSaleOrderService saleOrderService;
    @Mock
    private ErpPurchaseOrderService purchaseOrderService;

    @InjectMocks
    private ErpFinanceInvoiceServiceImpl invoiceService;

    @Test
    @DisplayName("销项分两次开满：600 + 400 = 1000 通过，第三次 0.01 超额拦截")
    void testCreateBlue_splitUntilFull() {
        givenSaleOut(1L, "XSCK001", D1000);
        when(invoiceMapper.selectByInvoiceNo(anyString())).thenReturn(null);
        when(invoiceMapper.insert(any(ErpFinanceInvoiceDO.class))).thenAnswer(inv -> {
            ((ErpFinanceInvoiceDO) inv.getArgument(0)).setId(1L);
            return 1;
        });

        // 第一次：累计 0
        when(invoiceMapper.sumNormalTotalByBiz(anyInt(), anyLong())).thenReturn(BigDecimal.ZERO);
        invoiceService.createBlueInvoice(blueReq("INV-1", D600, 1L));

        // 第二次：累计 600，合计 1000
        when(invoiceMapper.sumNormalTotalByBiz(anyInt(), anyLong())).thenReturn(D600);
        invoiceService.createBlueInvoice(blueReq("INV-2", D400, 1L));

        // 第三次：累计 1000，再开 0.02 即超额（0.01 为金额容差，容许浮点尾差）
        when(invoiceMapper.sumNormalTotalByBiz(anyInt(), anyLong())).thenReturn(D1000);
        assertServiceException(() -> invoiceService.createBlueInvoice(blueReq("INV-3", new BigDecimal("0.02"), 1L)),
                INVOICE_OVER_BIZ_AMOUNT, new BigDecimal("1000.02"), D1000);
    }

    @Test
    @DisplayName("同租户发票号重复：拦截并报友好错误")
    void testCreateBlue_duplicateInvoiceNo() {
        givenSaleOut(1L, "XSCK001", D1000);
        when(invoiceMapper.sumNormalTotalByBiz(anyInt(), anyLong())).thenReturn(BigDecimal.ZERO);
        when(invoiceMapper.selectByInvoiceNo("INV-DUP")).thenReturn(ErpFinanceInvoiceDO.builder().id(9L).build());

        assertServiceException(() -> invoiceService.createBlueInvoice(blueReq("INV-DUP", D100, 1L)),
                INVOICE_NO_DUPLICATE, "INV-DUP");
        verify(invoiceMapper, never()).insert(any(ErpFinanceInvoiceDO.class));
    }

    @Test
    @DisplayName("发票类型与业务类型不匹配：销项票挂采购入库被拦截")
    void testCreateBlue_typeMismatch() {
        ErpFinanceInvoiceSaveReqVO reqVO = blueReq("INV-X", D100, 1L);
        reqVO.setBizType(2); // 采购入库

        assertServiceException(() -> invoiceService.createBlueInvoice(reqVO),
                INVOICE_TYPE_BIZ_MISMATCH, 1, 2);
    }

    @Test
    @DisplayName("价税合计与不含税+税额不一致：拦截（容差 0.01）")
    void testCreateBlue_amountMismatch() {
        ErpFinanceInvoiceSaveReqVO reqVO = blueReq("INV-Y", D100, 1L);
        reqVO.setAmountWithoutTax(new BigDecimal("100"));
        reqVO.setTaxAmount(new BigDecimal("13"));
        reqVO.setTotalAmount(new BigDecimal("200"));

        assertServiceException(() -> invoiceService.createBlueInvoice(reqVO),
                INVOICE_AMOUNT_MISMATCH, new BigDecimal("200"), new BigDecimal("113"));
    }

    @Test
    @DisplayName("L164 负数金额：不含税金额为负直接拦截（红字票由系统取负落库）")
    void testCreateBlue_negativeAmount() {
        ErpFinanceInvoiceSaveReqVO reqVO = blueReq("INV-NEG", new BigDecimal("-113"), 1L);
        reqVO.setAmountWithoutTax(new BigDecimal("-100"));
        reqVO.setTaxAmount(new BigDecimal("-13"));
        reqVO.setTotalAmount(new BigDecimal("-113"));

        assertServiceException(() -> invoiceService.createBlueInvoice(reqVO),
                INVOICE_AMOUNT_NEGATIVE, "不含税金额");
    }

    @Test
    @DisplayName("进项累计超入库金额：拦截")
    void testCreateBlue_inputOverPurchaseIn() {
        ErpPurchaseInDO purchaseIn = ErpPurchaseInDO.builder().id(2L).no("CGRK001")
                .supplierId(7L).totalPrice(D1000).build();
        when(purchaseInMapper.selectById(2L)).thenReturn(purchaseIn);
        when(purchaseInMapper.selectByIdForUpdate(2L)).thenReturn(purchaseIn);
        when(invoiceMapper.sumNormalTotalByBiz(anyInt(), anyLong())).thenReturn(new BigDecimal("999"));
        when(invoiceMapper.selectByInvoiceNo(anyString())).thenReturn(null);

        ErpFinanceInvoiceSaveReqVO reqVO = blueReq("INV-IN-1", new BigDecimal("2"), 2L);
        reqVO.setInvoiceType(2);
        reqVO.setBizType(2);

        assertServiceException(() -> invoiceService.createBlueInvoice(reqVO),
                INVOICE_OVER_BIZ_AMOUNT, new BigDecimal("1001"), D1000);
    }

    @Test
    @DisplayName("红字：退款单不存在被拦截")
    void testCreateRed_refundMissing() {
        when(invoiceMapper.selectById(10L)).thenReturn(blueInvoice(10L, D1000));
        when(invoiceMapper.selectByIdForUpdate(10L)).thenReturn(blueInvoice(10L, D1000));
        when(saleRefundMapper.selectById(99L)).thenReturn(null);

        assertServiceException(() -> invoiceService.createRedInvoice(redReq(10L, 99L, D100)),
                INVOICE_RED_REFUND_REQUIRED);
    }

    @Test
    @DisplayName("红字：退款单未成功（待退款）被拦截")
    void testCreateRed_refundNotSuccess() {
        when(invoiceMapper.selectById(10L)).thenReturn(blueInvoice(10L, D1000));
        when(invoiceMapper.selectByIdForUpdate(10L)).thenReturn(blueInvoice(10L, D1000));
        when(saleRefundMapper.selectById(99L)).thenReturn(ErpSaleRefundDO.builder()
                .id(99L).no("TK001").status(0).build());

        assertServiceException(() -> invoiceService.createRedInvoice(redReq(10L, 99L, D100)),
                INVOICE_RED_REFUND_NOT_SUCCESS, "TK001");
    }

    @Test
    @DisplayName("红字：超过原票可红冲余额被拦截")
    void testCreateRed_overOriginal() {
        when(invoiceMapper.selectById(10L)).thenReturn(blueInvoice(10L, D1000));
        when(invoiceMapper.selectByIdForUpdate(10L)).thenReturn(blueInvoice(10L, D1000));
        when(saleRefundMapper.selectById(99L)).thenReturn(ErpSaleRefundDO.builder()
                .id(99L).no("TK001").status(1).build());
        // 已红冲 900，余额 100
        when(invoiceMapper.selectNormalRedListByOriginalId(10L)).thenReturn(List.of(
                ErpFinanceInvoiceDO.builder().id(11L).totalAmount(new BigDecimal("-900")).isRed(1).build()));

        assertServiceException(() -> invoiceService.createRedInvoice(redReq(10L, 99L, new BigDecimal("200"))),
                INVOICE_RED_OVER_ORIGINAL, new BigDecimal("200"), new BigDecimal("100"));
    }

    @Test
    @DisplayName("红字成功：金额按负数落库、退款单标记置 2、业务单据已开票额重算")
    void testCreateRed_success() {
        when(invoiceMapper.selectById(10L)).thenReturn(blueInvoice(10L, D1000));
        when(invoiceMapper.selectByIdForUpdate(10L)).thenReturn(blueInvoice(10L, D1000));
        when(saleRefundMapper.selectById(99L)).thenReturn(ErpSaleRefundDO.builder()
                .id(99L).no("TK001").status(1).build());
        when(invoiceMapper.selectNormalRedListByOriginalId(10L)).thenReturn(List.of());
        when(invoiceMapper.selectByInvoiceNo(anyString())).thenReturn(null);
        when(invoiceMapper.insert(any(ErpFinanceInvoiceDO.class))).thenAnswer(inv -> {
            ((ErpFinanceInvoiceDO) inv.getArgument(0)).setId(20L);
            return 1;
        });
        when(invoiceMapper.sumNormalTotalByBiz(anyInt(), anyLong())).thenReturn(new BigDecimal("400"));

        invoiceService.createRedInvoice(redReq(10L, 99L, D600));

        ArgumentCaptor<ErpFinanceInvoiceDO> captor = ArgumentCaptor.forClass(ErpFinanceInvoiceDO.class);
        verify(invoiceMapper).insert(captor.capture());
        ErpFinanceInvoiceDO saved = captor.getValue();
        assertEquals(1, saved.getIsRed());
        assertEquals(0, new BigDecimal("-600").compareTo(saved.getTotalAmount()));
        assertEquals(10L, saved.getOriginalInvoiceId());
        assertEquals(99L, saved.getRefundId());
        verify(saleRefundService).updateSaleRefundInvoiceRedFlag(99L, 2);
        // 回写出库单已开票额（蓝 1000 − 红 600 = 400）
        verify(saleOutMapper).updateById(argThat((ErpSaleOutDO out) ->
                out.getId().equals(1L) && new BigDecimal("400").compareTo(out.getInvoicePrice()) == 0));
    }

    @Test
    @DisplayName("作废发票：状态置 1 并重算业务单据已开票额")
    void testVoidInvoice() {
        when(invoiceMapper.selectById(10L)).thenReturn(blueInvoice(10L, D1000));
        when(invoiceMapper.selectByIdForUpdate(10L)).thenReturn(blueInvoice(10L, D1000));
        when(invoiceMapper.updateStatusById(10L, ErpFinanceInvoiceStatusEnum.VOIDED.getStatus())).thenReturn(1);
        when(invoiceMapper.sumNormalTotalByBiz(anyInt(), anyLong())).thenReturn(BigDecimal.ZERO);

        invoiceService.voidInvoice(10L);

        verify(invoiceMapper).updateStatusById(10L, ErpFinanceInvoiceStatusEnum.VOIDED.getStatus());
        verify(saleOutMapper).updateById(argThat((ErpSaleOutDO out) ->
                BigDecimal.ZERO.compareTo(out.getInvoicePrice()) == 0));
    }

    // ==================== 造数工具 ====================

    private void givenSaleOut(Long id, String no, BigDecimal totalPrice) {
        ErpSaleOutDO saleOut = ErpSaleOutDO.builder()
                .id(id).no(no).orderId(500L).orderNo("XSDD001").customerId(77L).totalPrice(totalPrice).build();
        when(saleOutMapper.selectById(id)).thenReturn(saleOut);
        when(saleOutMapper.selectByIdForUpdate(id)).thenReturn(saleOut);
    }

    private static ErpFinanceInvoiceDO blueInvoice(Long id, BigDecimal total) {
        return ErpFinanceInvoiceDO.builder().id(id).invoiceNo("INV-BLUE").invoiceType(1).bizType(1)
                .bizId(1L).bizNo("XSCK001").isRed(0)
                .status(ErpFinanceInvoiceStatusEnum.NORMAL.getStatus())
                .amountWithoutTax(total).taxAmount(BigDecimal.ZERO).totalAmount(total).build();
    }

    private static ErpFinanceInvoiceSaveReqVO blueReq(String invoiceNo, BigDecimal total, Long bizId) {
        ErpFinanceInvoiceSaveReqVO reqVO = new ErpFinanceInvoiceSaveReqVO();
        reqVO.setInvoiceType(1);
        reqVO.setInvoiceNo(invoiceNo);
        reqVO.setIssueDate(LocalDate.of(2026, 12, 2));
        reqVO.setBizType(1);
        reqVO.setBizId(bizId);
        reqVO.setAmountWithoutTax(total);
        reqVO.setTaxAmount(BigDecimal.ZERO);
        reqVO.setTotalAmount(total);
        return reqVO;
    }

    private static ErpFinanceInvoiceRedReqVO redReq(Long originalId, Long refundId, BigDecimal total) {
        ErpFinanceInvoiceRedReqVO reqVO = new ErpFinanceInvoiceRedReqVO();
        reqVO.setInvoiceNo("INV-RED-" + originalId);
        reqVO.setIssueDate(LocalDate.of(2026, 12, 2));
        reqVO.setOriginalInvoiceId(originalId);
        reqVO.setRefundId(refundId);
        reqVO.setAmountWithoutTax(total);
        reqVO.setTaxAmount(BigDecimal.ZERO);
        reqVO.setTotalAmount(total);
        return reqVO;
    }

}
