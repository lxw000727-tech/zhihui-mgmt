package cn.iocoder.yudao.module.erp.service.mrp;

import cn.iocoder.yudao.module.erp.api.mes.ErpProductBomProvider;
import cn.iocoder.yudao.module.erp.api.mes.dto.ErpProductBomComponentDTO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpGenerateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpGenerateRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.suggestion.ErpMrpSuggestionUpdateCountReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.mrp.ErpMrpRunDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.mrp.ErpMrpSuggestionDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockDO;
import cn.iocoder.yudao.module.erp.dal.mysql.mrp.ErpMrpRunMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.mrp.ErpMrpSuggestionMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.product.ErpProductMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.stock.ErpStockMapper;
import cn.iocoder.yudao.module.erp.api.mes.ErpWorkOrderPushProvider;
import cn.iocoder.yudao.module.erp.api.mes.dto.ErpWorkOrderPushResultDTO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertPurchaseReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertPurchaseRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertWorkOrderReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertWorkOrderRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order.ErpPurchaseOrderSaveReqVO;
import cn.iocoder.yudao.module.erp.service.purchase.ErpPurchaseOrderService;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.mrp.ErpMrpSuggestionStatusEnum;
import cn.iocoder.yudao.module.erp.enums.mrp.ErpMrpSuggestionTypeEnum;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.*;

import static cn.iocoder.yudao.framework.test.core.util.AssertUtils.assertServiceException;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * MRP 引擎单测（第④项 第一步+第二步）
 *
 * 覆盖：单层净算、多层逐层累乘、循环 BOM 报错指物料、可用+在途覆盖不出建议、
 * 建议分类（有 BOM 工单 / 无 BOM 请购）、映射缺失报错、建议量可改与作废状态校验。
 *
 * 说明：Mapper 全部 Mock，聚焦引擎算法；持久化正确性由 H2 库级用例与线上运算回归覆盖。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ErpMrpServiceImplTest {

    private static final BigDecimal B10 = new BigDecimal("10");

    @Mock
    private ErpMrpRunMapper mrpRunMapper;
    @Mock
    private ErpMrpSuggestionMapper mrpSuggestionMapper;
    @Mock
    private ErpSaleOrderMapper saleOrderMapper;
    @Mock
    private ErpSaleOrderItemMapper saleOrderItemMapper;
    @Mock
    private ErpProductMapper productMapper;
    @Mock
    private ErpStockMapper stockMapper;
    @Mock
    private ErpPurchaseOrderMapper purchaseOrderMapper;
    @Mock
    private ErpPurchaseOrderItemMapper purchaseOrderItemMapper;
    @Mock
    private ErpProductBomProvider productBomProvider;
    @Mock
    private ErpNoRedisDAO noRedisDAO;
    @Mock
    private ErpWorkOrderPushProvider workOrderPushProvider;
    @Mock
    private ErpPurchaseOrderService purchaseOrderService;

    @InjectMocks
    private ErpMrpServiceImpl mrpService;

    @BeforeEach
    void setUp() {
        // LambdaQueryWrapper 解析方法引用需要 TableInfo 缓存，纯 Mockito 环境下手工初始化
        initTableInfo(ErpSaleOrderDO.class, ErpProductDO.class, ErpStockDO.class);
        lenient().when(noRedisDAO.generate(anyString())).thenReturn("MRP20261202000001");
        lenient().when(mrpRunMapper.insert(any(ErpMrpRunDO.class))).thenAnswer(invocation -> {
            ErpMrpRunDO run = invocation.getArgument(0);
            run.setId(1L);
            return 1;
        });
        lenient().when(mrpRunMapper.selectListByDemandScope(anyString())).thenReturn(Collections.emptyList());
        lenient().when(mrpSuggestionMapper.selectListByStatus(anyInt())).thenReturn(Collections.emptyList());
        lenient().when(purchaseOrderMapper.selectListByStatus(anyInt())).thenReturn(Collections.emptyList());
        lenient().when(purchaseOrderItemMapper.selectTransitCountMapByOrderIdIn(any())).thenReturn(Collections.emptyMap());
    }

    @Test
    @DisplayName("单层算例：需求 10、可用 3、在途 0 → 父件净需求 7（工单），子件按 7 展开（请购）")
    void testGenerate_singleLevel() {
        givenDemand("XSDD20261201000001", item(100L, B10, BigDecimal.ZERO));
        givenProducts(product(100L, "P1", "成品P1"), product(101L, "C1", "子件C1"));
        givenBom(Map.of("P1", List.of(component("C1", BigDecimal.ONE))));
        givenStock(stock(100L, new BigDecimal("3"), BigDecimal.ZERO));

        ErpMrpGenerateRespVO resp = mrpService.generate(new ErpMrpGenerateReqVO());
        List<ErpMrpSuggestionDO> suggestions = captureSuggestions();

        assertEquals(2, suggestions.size());
        assertEquals(1, resp.getWorkOrderCount());
        assertEquals(1, resp.getPurchaseCount());

        ErpMrpSuggestionDO parent = findByCode(suggestions, "P1");
        assertEquals(ErpMrpSuggestionTypeEnum.WORK_ORDER.getType(), parent.getSuggestionType());
        assertDecimal("10", parent.getGrossCount());
        assertDecimal("3", parent.getStockAvailable());
        assertDecimal("0", parent.getTransitCount());
        assertDecimal("7", parent.getNetCount());
        assertDecimal("7", parent.getSuggestCount());

        ErpMrpSuggestionDO child = findByCode(suggestions, "C1");
        assertEquals(ErpMrpSuggestionTypeEnum.PURCHASE_REQUEST.getType(), child.getSuggestionType());
        assertDecimal("7", child.getGrossCount());
        assertDecimal("7", child.getNetCount());
    }

    @Test
    @DisplayName("L165 子集重算：旧建议来源含本次订单 → 先作废，避免同一订单重复出建议")
    void testGenerate_subsetRerun_voidsOverlappingPending() {
        givenDemand("SO-A", item(100L, B10, BigDecimal.ZERO));
        givenProducts(product(100L, "P1", "成品P1"));
        givenBom(Map.of());
        givenStock(stock(100L, BigDecimal.ZERO, BigDecimal.ZERO));
        ErpMrpSuggestionDO prior = ErpMrpSuggestionDO.builder().id(99L).runId(88L)
                .status(ErpMrpSuggestionStatusEnum.PENDING.getStatus())
                .sourceOrderNos("SO-A,SO-B").build();
        when(mrpSuggestionMapper.selectListByStatus(ErpMrpSuggestionStatusEnum.PENDING.getStatus()))
                .thenReturn(List.of(prior));

        mrpService.generate(new ErpMrpGenerateReqVO());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(mrpSuggestionMapper).updateStatusToVoidedByIds(captor.capture());
        assertEquals(List.of(99L), new ArrayList<>(captor.getValue()));
    }

    @Test
    @DisplayName("L165 不相交重算：旧建议来源与本次订单无交集 → 不作废")
    void testGenerate_disjointRerun_keepsPending() {
        givenDemand("SO-A", item(100L, B10, BigDecimal.ZERO));
        givenProducts(product(100L, "P1", "成品P1"));
        givenBom(Map.of());
        givenStock(stock(100L, BigDecimal.ZERO, BigDecimal.ZERO));
        ErpMrpSuggestionDO prior = ErpMrpSuggestionDO.builder().id(99L).runId(88L)
                .status(ErpMrpSuggestionStatusEnum.PENDING.getStatus())
                .sourceOrderNos("SO-B").build();
        when(mrpSuggestionMapper.selectListByStatus(ErpMrpSuggestionStatusEnum.PENDING.getStatus()))
                .thenReturn(List.of(prior));

        mrpService.generate(new ErpMrpGenerateReqVO());

        verify(mrpSuggestionMapper, never()).updateStatusToVoidedByIds(any());
    }

    @Test
    @DisplayName("多层算例：3 层逐层累乘（P1×1 → C1×2 → C2×3），需求按净需求传递")
    void testGenerate_multiLevel() {
        givenDemand("XSDD20261201000001", item(100L, B10, BigDecimal.ZERO));
        givenProducts(product(100L, "P1", "成品P1"), product(101L, "C1", "半成品C1"),
                product(102L, "C2", "子件C2"), product(103L, "C3", "原料C3"));
        givenBom(Map.of(
                "P1", List.of(component("C1", new BigDecimal("2"))),
                "C1", List.of(component("C2", new BigDecimal("3"))),
                "C2", List.of(component("C3", BigDecimal.ONE))));
        givenStock();

        mrpService.generate(new ErpMrpGenerateReqVO());
        List<ErpMrpSuggestionDO> suggestions = captureSuggestions();

        assertEquals(4, suggestions.size());
        assertDecimal("10", findByCode(suggestions, "P1").getNetCount());
        assertDecimal("20", findByCode(suggestions, "C1").getNetCount());
        assertDecimal("60", findByCode(suggestions, "C2").getNetCount());
        assertDecimal("60", findByCode(suggestions, "C3").getNetCount());
        assertEquals(ErpMrpSuggestionTypeEnum.WORK_ORDER.getType(),
                findByCode(suggestions, "C2").getSuggestionType());
        assertEquals(ErpMrpSuggestionTypeEnum.PURCHASE_REQUEST.getType(),
                findByCode(suggestions, "C3").getSuggestionType());
    }

    @Test
    @DisplayName("循环 BOM：报错并指出重复出现的物料，不死循环")
    void testGenerate_cycleBom() {
        givenDemand("XSDD20261201000001", item(100L, B10, BigDecimal.ZERO));
        givenProducts(product(100L, "P1", "成品P1"), product(101L, "C1", "半成品C1"));
        givenBom(Map.of("P1", List.of(component("C1", BigDecimal.ONE)),
                "C1", List.of(component("P1", BigDecimal.ONE))));
        givenStock();

        assertServiceException(() -> mrpService.generate(new ErpMrpGenerateReqVO()), MRP_BOM_CYCLE, "P1");
        verify(mrpSuggestionMapper, never()).insertBatch(anyCollection());
    }

    @Test
    @DisplayName("可用 + 在途已覆盖需求：不出建议，批次状态回退为已计算")
    void testGenerate_coveredByStockAndTransit() {
        givenDemand("XSDD20261201000001", item(100L, B10, BigDecimal.ZERO));
        givenProducts(product(100L, "P1", "成品P1"));
        givenBom(Map.of());
        givenStock(stock(100L, new BigDecimal("6"), BigDecimal.ZERO));
        // 在途 4
        when(purchaseOrderMapper.selectListByStatus(anyInt()))
                .thenReturn(List.of(ErpPurchaseOrderDO.builder().id(9L).build()));
        when(purchaseOrderItemMapper.selectTransitCountMapByOrderIdIn(any()))
                .thenReturn(Map.of(100L, new BigDecimal("4")));

        ErpMrpGenerateRespVO resp = mrpService.generate(new ErpMrpGenerateReqVO());

        assertEquals(0, resp.getSuggestionCount());
        verify(mrpSuggestionMapper, never()).insertBatch(anyCollection());
        ArgumentCaptor<ErpMrpRunDO> captor = ArgumentCaptor.forClass(ErpMrpRunDO.class);
        verify(mrpRunMapper, atLeastOnce()).updateById(captor.capture());
        assertEquals(0, captor.getValue().getStatus());
    }

    @Test
    @DisplayName("映射缺失：订单产品无条码时报错列明，不静默跳过")
    void testGenerate_productWithoutBarCode() {
        givenDemand("XSDD20261201000001", item(100L, B10, BigDecimal.ZERO));
        givenProducts(product(100L, "", "无条码产品"));
        givenBom(Map.of());
        givenStock();

        assertServiceException(() -> mrpService.generate(new ErpMrpGenerateReqVO()),
                MRP_ORDER_PRODUCT_NOT_MAPPED, "无条码产品(100)");
    }

    @Test
    @DisplayName("MES 物料不存在：订单产品条码未在 MES 主数据登记时报错列明")
    void testGenerate_itemNotInMes() {
        givenDemand("XSDD20261201000001", item(100L, B10, BigDecimal.ZERO));
        givenProducts(product(100L, "PX", "未登记产品"));
        givenBom(Map.of());
        givenStock();
        when(productBomProvider.getExistingItemCodes(any())).thenReturn(Collections.emptySet());

        assertServiceException(() -> mrpService.generate(new ErpMrpGenerateReqVO()),
                MRP_ORDER_PRODUCT_NOT_MAPPED, "PX");
    }

    @Test
    @DisplayName("建议量可改：待确认状态可改，非待确认被拦截")
    void testUpdateSuggestionCount() {
        ErpMrpSuggestionDO pending = ErpMrpSuggestionDO.builder().id(1L)
                .status(ErpMrpSuggestionStatusEnum.PENDING.getStatus()).build();
        when(mrpSuggestionMapper.selectById(1L)).thenReturn(pending);
        ErpMrpSuggestionUpdateCountReqVO reqVO = new ErpMrpSuggestionUpdateCountReqVO();
        reqVO.setId(1L);
        reqVO.setSuggestCount(new BigDecimal("5"));

        mrpService.updateSuggestionCount(reqVO);
        verify(mrpSuggestionMapper).updateById(argThat((ErpMrpSuggestionDO s) ->
                new BigDecimal("5").compareTo(s.getSuggestCount()) == 0));

        pending.setStatus(ErpMrpSuggestionStatusEnum.CONVERTED.getStatus());
        assertServiceException(() -> mrpService.updateSuggestionCount(reqVO),
                MRP_SUGGESTION_STATUS_INVALID, 1L);
    }

    @Test
    @DisplayName("作废建议：待确认可作废，已转正式单不可作废")
    void testVoidSuggestion() {
        ErpMrpSuggestionDO pending = ErpMrpSuggestionDO.builder().id(2L)
                .status(ErpMrpSuggestionStatusEnum.PENDING.getStatus()).build();
        when(mrpSuggestionMapper.selectById(2L)).thenReturn(pending);
        when(mrpSuggestionMapper.updateStatusById(eq(2L), anyInt())).thenReturn(1);

        mrpService.voidSuggestion(2L);
        verify(mrpSuggestionMapper).updateStatusById(2L, ErpMrpSuggestionStatusEnum.VOIDED.getStatus());

        pending.setStatus(ErpMrpSuggestionStatusEnum.CONVERTED.getStatus());
        assertServiceException(() -> mrpService.voidSuggestion(2L), MRP_SUGGESTION_STATUS_INVALID, 2L);
    }


    // ==================== 阶段 C：建议转正式单 ====================

    @Test
    @DisplayName("请购建议转采购订单：字段/数量正确，biz_no 与状态回填")
    void testConvertToPurchaseOrder_success() {
        ErpMrpSuggestionDO suggestion = ErpMrpSuggestionDO.builder().id(11L).runId(1L)
                .suggestionType(ErpMrpSuggestionTypeEnum.PURCHASE_REQUEST.getType())
                .productId(100L).itemCode("C1").suggestCount(new BigDecimal("7"))
                .status(ErpMrpSuggestionStatusEnum.PENDING.getStatus()).build();
        when(mrpSuggestionMapper.selectById(11L)).thenReturn(suggestion);
        when(productMapper.selectById(100L)).thenReturn(product(100L, "C1", "子件C1"));
        when(purchaseOrderService.createPurchaseOrder(any(ErpPurchaseOrderSaveReqVO.class))).thenReturn(9001L);
        ErpPurchaseOrderDO order = ErpPurchaseOrderDO.builder().id(9001L).no("CGDD20261202000001").build();
        when(purchaseOrderMapper.selectById(9001L)).thenReturn(order);
        when(mrpSuggestionMapper.updateStatusToConverted(11L, "CGDD20261202000001")).thenReturn(1);

        ErpMrpConvertPurchaseReqVO reqVO = new ErpMrpConvertPurchaseReqVO();
        reqVO.setSuggestionId(11L);
        reqVO.setSupplierId(2048L);
        ErpMrpConvertPurchaseRespVO resp = mrpService.convertToPurchaseOrder(reqVO);

        assertEquals(9001L, resp.getOrderId());
        assertEquals("CGDD20261202000001", resp.getOrderNo());
        ArgumentCaptor<ErpPurchaseOrderSaveReqVO> captor =
                ArgumentCaptor.forClass(ErpPurchaseOrderSaveReqVO.class);
        verify(purchaseOrderService).createPurchaseOrder(captor.capture());
        ErpPurchaseOrderSaveReqVO saved = captor.getValue();
        assertEquals(2048L, saved.getSupplierId());
        assertEquals(1, saved.getItems().size());
        assertEquals(100L, saved.getItems().get(0).getProductId());
        assertDecimal("7", saved.getItems().get(0).getCount());
        verify(mrpSuggestionMapper).updateStatusToConverted(11L, "CGDD20261202000001");
    }

    @Test
    @DisplayName("请购建议二次转单被拦截（状态已非待确认），不重复建单")
    void testConvertToPurchaseOrder_secondTimeBlocked() {
        ErpMrpSuggestionDO converted = ErpMrpSuggestionDO.builder().id(12L)
                .suggestionType(ErpMrpSuggestionTypeEnum.PURCHASE_REQUEST.getType())
                .status(ErpMrpSuggestionStatusEnum.CONVERTED.getStatus()).build();
        when(mrpSuggestionMapper.selectById(12L)).thenReturn(converted);
        ErpMrpConvertPurchaseReqVO reqVO = new ErpMrpConvertPurchaseReqVO();
        reqVO.setSuggestionId(12L);
        reqVO.setSupplierId(2048L);

        assertServiceException(() -> mrpService.convertToPurchaseOrder(reqVO), MRP_SUGGESTION_STATUS_INVALID, 12L);
        verify(purchaseOrderService, never()).createPurchaseOrder(any());
    }

    @Test
    @DisplayName("作废建议不可转单")
    void testConvertToPurchaseOrder_voidedBlocked() {
        ErpMrpSuggestionDO voided = ErpMrpSuggestionDO.builder().id(13L)
                .suggestionType(ErpMrpSuggestionTypeEnum.PURCHASE_REQUEST.getType())
                .status(ErpMrpSuggestionStatusEnum.VOIDED.getStatus()).build();
        when(mrpSuggestionMapper.selectById(13L)).thenReturn(voided);
        ErpMrpConvertPurchaseReqVO reqVO = new ErpMrpConvertPurchaseReqVO();
        reqVO.setSuggestionId(13L);
        reqVO.setSupplierId(2048L);

        assertServiceException(() -> mrpService.convertToPurchaseOrder(reqVO), MRP_SUGGESTION_STATUS_INVALID, 13L);
        verify(purchaseOrderService, never()).createPurchaseOrder(any());
    }

    @Test
    @DisplayName("类型不匹配：工单建议不能转采购订单")
    void testConvertToPurchaseOrder_typeMismatch() {
        ErpMrpSuggestionDO workOrder = ErpMrpSuggestionDO.builder().id(14L)
                .suggestionType(ErpMrpSuggestionTypeEnum.WORK_ORDER.getType())
                .status(ErpMrpSuggestionStatusEnum.PENDING.getStatus()).build();
        when(mrpSuggestionMapper.selectById(14L)).thenReturn(workOrder);
        ErpMrpConvertPurchaseReqVO reqVO = new ErpMrpConvertPurchaseReqVO();
        reqVO.setSuggestionId(14L);
        reqVO.setSupplierId(2048L);

        assertServiceException(() -> mrpService.convertToPurchaseOrder(reqVO), MRP_CONVERT_TYPE_INVALID, 14L);
    }

    @Test
    @DisplayName("工单建议转工单：走桥接入口，回填首个工单号")
    void testConvertToWorkOrder_success() {
        ErpMrpSuggestionDO suggestion = ErpMrpSuggestionDO.builder().id(21L)
                .suggestionType(ErpMrpSuggestionTypeEnum.WORK_ORDER.getType())
                .sourceOrderNos("XSDD20261201000001")
                .status(ErpMrpSuggestionStatusEnum.PENDING.getStatus()).build();
        when(mrpSuggestionMapper.selectById(21L)).thenReturn(suggestion);
        ErpSaleOrderDO order = ErpSaleOrderDO.builder().id(1L).no("XSDD20261201000001").build();
        when(saleOrderMapper.selectById(1L)).thenReturn(order);
        ErpWorkOrderPushResultDTO pushResult = new ErpWorkOrderPushResultDTO();
        pushResult.setCreatedCount(1);
        pushResult.setSkippedCount(0);
        pushResult.setWorkOrderCodes(List.of("WO20261202001"));
        when(workOrderPushProvider.pushBySaleOrder(1L)).thenReturn(pushResult);
        when(mrpSuggestionMapper.updateStatusToConverted(21L, "WO20261202001")).thenReturn(1);

        ErpMrpConvertWorkOrderReqVO reqVO = new ErpMrpConvertWorkOrderReqVO();
        reqVO.setSuggestionId(21L);
        reqVO.setOrderId(1L);
        ErpMrpConvertWorkOrderRespVO resp = mrpService.convertToWorkOrder(reqVO);

        assertEquals(1, resp.getCreatedCount());
        assertEquals("WO20261202001", resp.getBizNo());
        verify(workOrderPushProvider).pushBySaleOrder(1L);
        verify(mrpSuggestionMapper).updateStatusToConverted(21L, "WO20261202001");
    }

    @Test
    @DisplayName("工单转单：来源订单不在需求来源中则拦截，不建单")
    void testConvertToWorkOrder_orderMismatch() {
        ErpMrpSuggestionDO suggestion = ErpMrpSuggestionDO.builder().id(22L)
                .suggestionType(ErpMrpSuggestionTypeEnum.WORK_ORDER.getType())
                .sourceOrderNos("XSDD20261201000001")
                .status(ErpMrpSuggestionStatusEnum.PENDING.getStatus()).build();
        when(mrpSuggestionMapper.selectById(22L)).thenReturn(suggestion);
        when(saleOrderMapper.selectById(2L)).thenReturn(ErpSaleOrderDO.builder().id(2L).no("XSDD20261201000009").build());

        ErpMrpConvertWorkOrderReqVO reqVO = new ErpMrpConvertWorkOrderReqVO();
        reqVO.setSuggestionId(22L);
        reqVO.setOrderId(2L);
        assertServiceException(() -> mrpService.convertToWorkOrder(reqVO),
                MRP_WORK_ORDER_ORDER_MISMATCH, "XSDD20261201000009");
        verify(workOrderPushProvider, never()).pushBySaleOrder(anyLong());
    }

    @Test
    @DisplayName("工单转单：桥接因剩余量已被人工下推而无新增工单时拦截并给出原因")
    void testConvertToWorkOrder_noRemaining() {
        ErpMrpSuggestionDO suggestion = ErpMrpSuggestionDO.builder().id(23L)
                .suggestionType(ErpMrpSuggestionTypeEnum.WORK_ORDER.getType())
                .sourceOrderNos("XSDD20261201000001")
                .status(ErpMrpSuggestionStatusEnum.PENDING.getStatus()).build();
        when(mrpSuggestionMapper.selectById(23L)).thenReturn(suggestion);
        when(saleOrderMapper.selectById(1L)).thenReturn(ErpSaleOrderDO.builder().id(1L).no("XSDD20261201000001").build());
        ErpWorkOrderPushResultDTO pushResult = new ErpWorkOrderPushResultDTO();
        pushResult.setCreatedCount(0);
        pushResult.setWorkOrderCodes(List.of());
        when(workOrderPushProvider.pushBySaleOrder(1L)).thenReturn(pushResult);

        ErpMrpConvertWorkOrderReqVO reqVO = new ErpMrpConvertWorkOrderReqVO();
        reqVO.setSuggestionId(23L);
        reqVO.setOrderId(1L);
        assertServiceException(() -> mrpService.convertToWorkOrder(reqVO), MRP_WORK_ORDER_PUSH_EMPTY);
        verify(mrpSuggestionMapper, never()).updateStatusToConverted(anyLong(), anyString());
    }

    // ==================== 造数与断言工具 ====================

    private static void initTableInfo(Class<?>... entityClasses) {
        for (Class<?> entityClass : entityClasses) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                    entityClass);
        }
    }

    private void givenDemand(String orderNo, ErpSaleOrderItemDO... items) {
        ErpSaleOrderDO order = ErpSaleOrderDO.builder().id(1L).no(orderNo).status(20).closed(false).build();
        when(saleOrderMapper.selectList(any())).thenReturn(List.of(order));
        when(saleOrderItemMapper.selectListByOrderIds(any())).thenReturn(Arrays.asList(items));
    }

    private void givenProducts(ErpProductDO... products) {
        when(productMapper.selectBatchIds(any())).thenReturn(Arrays.asList(products));
        when(productMapper.selectList(any())).thenReturn(Arrays.asList(products));
        when(productBomProvider.getExistingItemCodes(any()))
                .thenAnswer(invocation -> {
                    Collection<String> codes = invocation.getArgument(0);
                    Set<String> existing = new HashSet<>();
                    if (codes == null) {
                        return existing;
                    }
                    for (ErpProductDO product : products) {
                        if (product.getBarCode() != null && codes.contains(product.getBarCode())) {
                            existing.add(product.getBarCode());
                        }
                    }
                    return existing;
                });
    }

    private void givenBom(Map<String, List<ErpProductBomComponentDTO>> bom) {
        when(productBomProvider.getBomComponentMap(any())).thenAnswer(invocation -> {
            Collection<String> codes = invocation.getArgument(0);
            Map<String, List<ErpProductBomComponentDTO>> result = new HashMap<>();
            for (String code : codes) {
                result.put(code, bom.getOrDefault(code, Collections.emptyList()));
            }
            return result;
        });
    }

    private void givenStock(ErpStockDO... stocks) {
        when(stockMapper.selectList(any())).thenReturn(Arrays.asList(stocks));
    }

    private List<ErpMrpSuggestionDO> captureSuggestions() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<ErpMrpSuggestionDO>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(mrpSuggestionMapper).insertBatch(captor.capture());
        return new ArrayList<>(captor.getValue());
    }

    private static ErpMrpSuggestionDO findByCode(List<ErpMrpSuggestionDO> suggestions, String code) {
        return suggestions.stream().filter(s -> code.equals(s.getItemCode())).findFirst()
                .orElseThrow(() -> new AssertionError("未找到物料 " + code + " 的建议"));
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "期望 " + expected + "，实际 " + actual);
    }

    private static ErpSaleOrderItemDO item(Long productId, BigDecimal count, BigDecimal outCount) {
        return ErpSaleOrderItemDO.builder().id(productId + 1000).orderId(1L).productId(productId)
                .count(count).outCount(outCount).build();
    }

    private static ErpProductDO product(Long id, String barCode, String name) {
        ErpProductDO product = new ErpProductDO();
        product.setId(id);
        product.setBarCode(barCode);
        product.setName(name);
        return product;
    }

    private static ErpProductBomComponentDTO component(String code, BigDecimal quantity) {
        return new ErpProductBomComponentDTO(code, quantity);
    }

    private static ErpStockDO stock(Long productId, BigDecimal count, BigDecimal reserved) {
        ErpStockDO stock = new ErpStockDO();
        stock.setId(productId + 5000);
        stock.setProductId(productId);
        stock.setCount(count);
        stock.setReservedCount(reserved);
        return stock;
    }

}
