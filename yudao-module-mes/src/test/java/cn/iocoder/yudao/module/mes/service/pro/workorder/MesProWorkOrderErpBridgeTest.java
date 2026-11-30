package cn.iocoder.yudao.module.mes.service.pro.workorder;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.api.event.ErpSaleOrderFlowCheckEvent;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderItemDO;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.sale.ErpCustomerService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderService;
import cn.iocoder.yudao.module.mes.controller.admin.pro.workorder.vo.MesProWorkOrderSaveReqVO;
import cn.iocoder.yudao.module.mes.dal.dataobject.md.item.MesMdItemDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.pro.workorder.MesProWorkOrderDO;
import cn.iocoder.yudao.module.mes.dal.mysql.pro.workorder.MesProWorkOrderMapper;
import cn.iocoder.yudao.module.mes.enums.pro.MesProWorkOrderSourceTypeEnum;
import cn.iocoder.yudao.module.mes.enums.pro.MesProWorkOrderStatusEnum;
import cn.iocoder.yudao.module.mes.service.md.autocode.MesMdAutoCodeRecordService;
import cn.iocoder.yudao.module.mes.service.md.client.MesMdClientService;
import cn.iocoder.yudao.module.mes.service.md.item.MesMdItemService;
import cn.iocoder.yudao.module.mes.service.md.item.MesMdProductBomService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static cn.iocoder.yudao.module.mes.enums.ErrorCodeConstants.PRO_WORK_ORDER_ERP_ITEM_NOT_MATCH;
import static cn.iocoder.yudao.module.mes.enums.ErrorCodeConstants.PRO_WORK_ORDER_ERP_ORDER_CLOSE_HAS_UNFINISHED;
import static cn.iocoder.yudao.module.mes.enums.ErrorCodeConstants.PRO_WORK_ORDER_ERP_ORDER_UNAPPROVE_HAS_NOT_CANCELED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link MesProWorkOrderErpBridge} 的单元测试：流转校验（L55/L56）与下推剩余量分配（L43/L57e）
 */
class MesProWorkOrderErpBridgeTest extends BaseMockitoUnitTest {

    private static final Long ORDER_ID = 100L;
    private static final String ORDER_NO = "XSDD20261130000001";
    private static final Integer ERP_SOURCE_TYPE = MesProWorkOrderSourceTypeEnum.ERP_SALE_ORDER.getType();

    @InjectMocks
    private MesProWorkOrderErpBridge bridge;

    @Mock
    private ErpSaleOrderService saleOrderService;
    @Mock
    private ErpProductService productService;
    @Mock
    private ErpCustomerService customerService;
    @Mock
    private MesMdItemService itemService;
    @Mock
    private MesMdProductBomService productBomService;
    @Mock
    private MesMdClientService clientService;
    @Mock
    private MesMdAutoCodeRecordService autoCodeRecordService;
    @Mock
    private MesProWorkOrderService workOrderService;
    @Mock
    private MesProWorkOrderMapper workOrderMapper;

    // ==================== 修复 3（L56）：监听器入口 fail-fast ====================

    @Test
    @DisplayName("监听器：type 为 null → IllegalStateException，且不查工单")
    void testValidateSaleOrderFlow_typeNull() {
        ErpSaleOrderFlowCheckEvent event = buildEvent(ORDER_NO);
        event.setType(null);

        assertThrows(IllegalStateException.class, () -> bridge.validateSaleOrderFlow(event));
        verifyNoInteractions(workOrderMapper);
    }

    @Test
    @DisplayName("监听器：orderNo 为 null → IllegalStateException，且不查工单")
    void testValidateSaleOrderFlow_orderNoNull() {
        ErpSaleOrderFlowCheckEvent event = buildEvent(null);
        event.setType(ErpSaleOrderFlowCheckEvent.Type.CLOSE);

        assertThrows(IllegalStateException.class, () -> bridge.validateSaleOrderFlow(event));
        verifyNoInteractions(workOrderMapper);
    }

    @Test
    @DisplayName("监听器：orderNo 为空白串 → IllegalStateException，且不查工单")
    void testValidateSaleOrderFlow_orderNoBlank() {
        ErpSaleOrderFlowCheckEvent event = buildEvent("   ");
        event.setType(ErpSaleOrderFlowCheckEvent.Type.UNAPPROVE);

        assertThrows(IllegalStateException.class, () -> bridge.validateSaleOrderFlow(event));
        verifyNoInteractions(workOrderMapper);
    }

    // ==================== 修复 1（L55）：监听器走当前读 ====================

    @Test
    @DisplayName("监听器：必须调用当前读方法 selectListByOrderSourceCodeForUpdate，而非普通查询")
    void testValidateSaleOrderFlow_useCurrentRead() {
        when(workOrderMapper.selectListByOrderSourceCodeForUpdate(ORDER_NO, ERP_SOURCE_TYPE)).thenReturn(List.of());

        bridge.validateSaleOrderFlow(buildEvent(ORDER_NO).setType(ErpSaleOrderFlowCheckEvent.Type.CLOSE));

        verify(workOrderMapper).selectListByOrderSourceCodeForUpdate(ORDER_NO, ERP_SOURCE_TYPE);
        verify(workOrderMapper, never()).selectListByOrderSourceCode(anyString());
    }

    @Test
    @DisplayName("监听器：CLOSE 遇未完工工单 → 阻断")
    void testValidateSaleOrderFlow_closeBlocksUnfinished() {
        when(workOrderMapper.selectListByOrderSourceCodeForUpdate(ORDER_NO, ERP_SOURCE_TYPE))
                .thenReturn(List.of(buildWorkOrder("WO1", MesProWorkOrderStatusEnum.PREPARE)));

        ServiceException ex = assertThrows(ServiceException.class, () -> bridge.validateSaleOrderFlow(
                buildEvent(ORDER_NO).setType(ErpSaleOrderFlowCheckEvent.Type.CLOSE)));
        assertEquals(PRO_WORK_ORDER_ERP_ORDER_CLOSE_HAS_UNFINISHED.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("监听器：UNAPPROVE 遇未取消工单 → 阻断")
    void testValidateSaleOrderFlow_unapproveBlocksNotCanceled() {
        when(workOrderMapper.selectListByOrderSourceCodeForUpdate(ORDER_NO, ERP_SOURCE_TYPE))
                .thenReturn(List.of(buildWorkOrder("WO1", MesProWorkOrderStatusEnum.FINISHED)));

        ServiceException ex = assertThrows(ServiceException.class, () -> bridge.validateSaleOrderFlow(
                buildEvent(ORDER_NO).setType(ErpSaleOrderFlowCheckEvent.Type.UNAPPROVE)));
        assertEquals(PRO_WORK_ORDER_ERP_ORDER_UNAPPROVE_HAS_NOT_CANCELED.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("监听器：无工单 → 放行")
    void testValidateSaleOrderFlow_noWorkOrderPass() {
        when(workOrderMapper.selectListByOrderSourceCodeForUpdate(ORDER_NO, ERP_SOURCE_TYPE)).thenReturn(List.of());

        bridge.validateSaleOrderFlow(buildEvent(ORDER_NO).setType(ErpSaleOrderFlowCheckEvent.Type.CLOSE));
        bridge.validateSaleOrderFlow(buildEvent(ORDER_NO).setType(ErpSaleOrderFlowCheckEvent.Type.UNAPPROVE));
    }

    @Test
    @DisplayName("监听器：CLOSE 遇已完成/已取消工单 → 放行")
    void testValidateSaleOrderFlow_closePassesFinishedAndCanceled() {
        when(workOrderMapper.selectListByOrderSourceCodeForUpdate(ORDER_NO, ERP_SOURCE_TYPE)).thenReturn(List.of(
                buildWorkOrder("WO1", MesProWorkOrderStatusEnum.FINISHED),
                buildWorkOrder("WO2", MesProWorkOrderStatusEnum.CANCELED)));

        bridge.validateSaleOrderFlow(buildEvent(ORDER_NO).setType(ErpSaleOrderFlowCheckEvent.Type.CLOSE));
    }

    @Test
    @DisplayName("监听器：UNAPPROVE 遇全部已取消工单 → 放行")
    void testValidateSaleOrderFlow_unapprovePassesCanceled() {
        when(workOrderMapper.selectListByOrderSourceCodeForUpdate(ORDER_NO, ERP_SOURCE_TYPE))
                .thenReturn(List.of(buildWorkOrder("WO1", MesProWorkOrderStatusEnum.CANCELED)));

        bridge.validateSaleOrderFlow(buildEvent(ORDER_NO).setType(ErpSaleOrderFlowCheckEvent.Type.UNAPPROVE));
    }

    // ==================== 修复 4（L43）：剩余量按产品分配 ====================

    @ParameterizedTest(name = "两行 100/50，已推 {0} → 生成 [{1}, {2}]")
    @CsvSource({"0,100,50", "80,20,50", "120,0,30", "150,0,0"})
    @DisplayName("剩余量：同产品两行，已推量只扣一次")
    void testCreateWorkOrders_remainingAllocation(long pushed, long expect1, long expect2) {
        mockOrderAndLines(new long[]{PRODUCT_ID, 100}, new long[]{PRODUCT_ID, 50});
        when(workOrderMapper.selectListByOrderSourceCode(ORDER_NO))
                .thenReturn(pushed == 0 ? List.of() : List.of(buildExistWorkOrder(pushed)));

        List<BigDecimal> expect = sumExpect(expect1, expect2);
        List<BigDecimal> quantities = createAndCapture(expect.size());

        assertEquals(expect, quantities);
    }

    @Test
    @DisplayName("剩余量：三行 10/20/30，已推 25 → 0/5/30")
    void testCreateWorkOrders_threeLinesAllocation() {
        mockOrderAndLines(new long[]{PRODUCT_ID, 10}, new long[]{PRODUCT_ID, 20}, new long[]{PRODUCT_ID, 30});
        when(workOrderMapper.selectListByOrderSourceCode(ORDER_NO)).thenReturn(List.of(buildExistWorkOrder(25)));

        List<BigDecimal> quantities = createAndCapture(2);

        assertEquals(List.of(bd(5), bd(30)), quantities);
    }

    @Test
    @DisplayName("剩余量：两产品混合，各算各的已推池")
    void testCreateWorkOrders_twoProductsSeparatePools() {
        mockOrderAndLines(new long[]{PRODUCT_ID, 100}, new long[]{OTHER_PRODUCT_ID, 50}, new long[]{PRODUCT_ID, 120});
        when(workOrderMapper.selectListByOrderSourceCode(ORDER_NO))
                .thenReturn(List.of(buildExistWorkOrder(ITEM_ID, 80)));

        List<BigDecimal> quantities = createAndCapture(3);

        assertEquals(List.of(bd(20), bd(50), bd(120)), quantities);
    }

    @Test
    @DisplayName("剩余量：已取消工单不计入已推量（取消后重推可补足）")
    void testCreateWorkOrders_canceledWorkOrderIgnored() {
        mockOrderAndLines(new long[]{PRODUCT_ID, 100}, new long[]{PRODUCT_ID, 50});
        when(workOrderMapper.selectListByOrderSourceCode(ORDER_NO)).thenReturn(List.of(
                buildExistWorkOrder(ITEM_ID, 100).setStatus(MesProWorkOrderStatusEnum.CANCELED.getStatus())));

        List<BigDecimal> quantities = createAndCapture(2);

        assertEquals(List.of(bd(100), bd(50)), quantities);
    }

    // ==================== 护栏：id 空间（工单 productId 必须是 MES 物料 id） ====================

    @Test
    @DisplayName("护栏①：下推新建工单的 productId 必须是 MES 物料 id，不能是 ERP 产品 id")
    void testCreateWorkOrders_productIdIsMesItemId() {
        mockOrderAndLines(new long[]{PRODUCT_ID, 100});

        List<MesProWorkOrderSaveReqVO> reqVOs = createAndCaptureVOs(1);

        assertEquals(ITEM_ID, reqVOs.get(0).getProductId());
        assertNotEquals(PRODUCT_ID, reqVOs.get(0).getProductId());
    }

    @Test
    @DisplayName("护栏②：ERP 产品 id 与 MES 物料 id 错开 + 已有部分已推 → 剩余量正确扣减，不超推")
    void testCreateWorkOrders_idSpaceDivergedStillDeducts() {
        // 前提：两套主数据的 id 故意错开（ERP 产品 3001 / MES 物料 4001），主键无相等保证
        assertNotEquals(PRODUCT_ID, ITEM_ID);
        // 同产品两行 100 / 50，已有已推工单 80（productId 为 MES 物料 id 4001）
        mockOrderAndLines(new long[]{PRODUCT_ID, 100}, new long[]{PRODUCT_ID, 50});
        when(workOrderMapper.selectListByOrderSourceCode(ORDER_NO))
                .thenReturn(List.of(buildExistWorkOrder(ITEM_ID, 80)));

        List<BigDecimal> quantities = createAndCapture(2);

        // 若查池键误用 ERP 产品 id，池查不到 → covered=0 → 生成 100/50（超推 80）
        assertEquals(List.of(bd(20), bd(50)), quantities);
        assertEquals(0, bd(20).add(bd(50)).add(bd(80)).compareTo(bd(150)));
    }

    // ==================== 修复 5（L57e）：产品/物料每行只查一次 ====================

    @Test
    @DisplayName("产品查询次数 = 订单行数（不重复调用）")
    void testCreateWorkOrders_getProductCalledOncePerLine() {
        mockOrderAndLines(new long[]{PRODUCT_ID, 100}, new long[]{OTHER_PRODUCT_ID, 50}, new long[]{PRODUCT_ID, 120});

        createAndCapture(3);

        verify(productService, times(3)).getProduct(any());
        verify(itemService, times(3)).getItemByCode(anyString());
    }

    @Test
    @DisplayName("物料匹配失败：一次性抛 PRO_WORK_ORDER_ERP_ITEM_NOT_MATCH，且不创建工单")
    void testCreateWorkOrders_itemNotMatch() {
        // 订单只有一行，且该行的产品条码匹配不到 MES 物料
        when(saleOrderService.validateSaleOrderForUpdate(ORDER_ID))
                .thenReturn(new ErpSaleOrderDO().setNo(ORDER_NO).setOrderTime(LocalDateTime.now()));
        when(saleOrderService.getSaleOrderItemListByOrderId(ORDER_ID))
                .thenReturn(List.of(new ErpSaleOrderItemDO().setProductId(PRODUCT_ID).setCount(bd(100))));
        when(productService.getProduct(PRODUCT_ID)).thenReturn(new ErpProductDO().setId(PRODUCT_ID).setBarCode("NO-ITEM"));
        when(itemService.getItemByCode("NO-ITEM")).thenReturn(null);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> bridge.createWorkOrdersFromSaleOrder(ORDER_ID));
        assertEquals(PRO_WORK_ORDER_ERP_ITEM_NOT_MATCH.getCode(), ex.getCode());
        verify(workOrderService, never()).createWorkOrder(any());
    }

    // ==================== 辅助方法 ====================

    private static final long PRODUCT_ID = 3001L;
    private static final long OTHER_PRODUCT_ID = 3002L;
    private static final long ITEM_ID = 4001L;
    private static final long OTHER_ITEM_ID = 4002L;

    private ErpSaleOrderFlowCheckEvent buildEvent(String orderNo) {
        return new ErpSaleOrderFlowCheckEvent(this).setOrderId(ORDER_ID).setOrderNo(orderNo);
    }

    private MesProWorkOrderDO buildWorkOrder(String code, MesProWorkOrderStatusEnum status) {
        return new MesProWorkOrderDO().setCode(code).setStatus(status.getStatus())
                .setOrderSourceType(ERP_SOURCE_TYPE).setOrderSourceCode(ORDER_NO);
    }

    private MesProWorkOrderDO buildExistWorkOrder(long quantity) {
        return buildExistWorkOrder(ITEM_ID, quantity);
    }

    /**
     * 构造已推工单：productId 必须是 MES 物料 id（生产语义：工单创建时 .setProductId(mesItem.getId())），
     * 不是 ERP 产品 id —— 两套主数据仅靠 erp_product.bar_code = mes_md_item.code 关联，主键无相等保证
     */
    private MesProWorkOrderDO buildExistWorkOrder(long productId, long quantity) {
        return new MesProWorkOrderDO().setProductId(productId).setQuantity(bd(quantity))
                .setStatus(MesProWorkOrderStatusEnum.PREPARE.getStatus())
                .setOrderSourceType(ERP_SOURCE_TYPE).setOrderSourceCode(ORDER_NO);
    }

    /**
     * 构造订单与订单行（lines 为 {产品编号, 数量} 序列），并 mock 产品与 MES 物料
     */
    private void mockOrderAndLines(long[]... lines) {
        ErpSaleOrderDO order = new ErpSaleOrderDO().setNo(ORDER_NO).setOrderTime(LocalDateTime.now());
        when(saleOrderService.validateSaleOrderForUpdate(ORDER_ID)).thenReturn(order);
        List<ErpSaleOrderItemDO> orderItems = new ArrayList<>(lines.length);
        for (long[] line : lines) {
            orderItems.add(new ErpSaleOrderItemDO().setProductId(line[0]).setCount(bd(line[1])));
        }
        when(saleOrderService.getSaleOrderItemListByOrderId(ORDER_ID)).thenReturn(orderItems);
        // 产品与物料主数据
        when(productService.getProduct(any())).thenAnswer(invocation -> {
            Long productId = invocation.getArgument(0);
            String barCode = productId == PRODUCT_ID ? "M-ITEM-1" : "M-ITEM-2";
            return new ErpProductDO().setId(productId).setBarCode(barCode).setName("产品" + productId);
        });
        lenient().when(itemService.getItemByCode(anyString())).thenAnswer(invocation -> {
            String barCode = invocation.getArgument(0);
            return "M-ITEM-1".equals(barCode)
                    ? new MesMdItemDO().setId(ITEM_ID).setCode(barCode).setName("物料1")
                    : new MesMdItemDO().setId(OTHER_ITEM_ID).setCode(barCode).setName("物料2");
        });
        lenient().when(autoCodeRecordService.generateAutoCode(anyString())).thenReturn("WO-CODE");
        lenient().when(productBomService.getProductBomListByItemIds(any())).thenReturn(List.of());
    }

    private List<BigDecimal> createAndCapture(int expectedCreateCount) {
        return createAndCaptureVOs(expectedCreateCount).stream().map(MesProWorkOrderSaveReqVO::getQuantity).toList();
    }

    private List<MesProWorkOrderSaveReqVO> createAndCaptureVOs(int expectedCreateCount) {
        bridge.createWorkOrdersFromSaleOrder(ORDER_ID);
        ArgumentCaptor<MesProWorkOrderSaveReqVO> captor = ArgumentCaptor.forClass(MesProWorkOrderSaveReqVO.class);
        verify(workOrderService, times(expectedCreateCount)).createWorkOrder(captor.capture());
        return captor.getAllValues();
    }

    private static BigDecimal bd(long value) {
        return BigDecimal.valueOf(value);
    }

    private static List<BigDecimal> sumExpect(long... values) {
        List<BigDecimal> result = new ArrayList<>(values.length);
        for (long value : values) {
            if (value > 0) {
                result.add(bd(value));
            }
        }
        return result;
    }

}
