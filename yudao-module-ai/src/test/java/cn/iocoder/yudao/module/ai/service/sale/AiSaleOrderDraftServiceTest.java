package cn.iocoder.yudao.module.ai.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftCreateReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftSubmitReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.sale.AiSaleOrderDraftDO;
import cn.iocoder.yudao.module.ai.dal.mysql.sale.AiSaleOrderDraftMapper;
import cn.iocoder.yudao.module.ai.enums.model.AiPlatformEnum;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderSaveReqVO;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderService;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * AI 起草销售订单：抽取、主数据匹配、草稿态、diff、幂等
 */
class AiSaleOrderDraftServiceTest extends BaseMockitoUnitTest {

    @InjectMocks
    private AiSaleOrderDraftService service;

    @Mock
    private AiSaleOrderDraftMapper draftMapper;
    @Mock
    private AiModelService modelService;
    @Mock
    private cn.iocoder.yudao.framework.common.biz.system.logger.OperateLogCommonApi operateLogApi;
    @Mock
    private cn.iocoder.yudao.module.system.api.permission.PermissionApi permissionApi;
    @Mock
    private JdbcTemplate jdbcTemplate;
    @Mock
    private ErpSaleOrderService saleOrderService;
    @Mock
    private ChatModel chatModel;

    private final String modelJson = "{\"customerName\":\"比亚迪\",\"items\":[{\"productName\":\"P1\",\"count\":10,\"price\":100}],\"remark\":\"AI备注\"}";

    @BeforeEach
    void setUp() {
        TenantContextHolder.setTenantId(1L);
        AiModelDO model = new AiModelDO().setId(6L).setModel("qwen").setPlatform(AiPlatformEnum.TONG_YI.getPlatform());
        lenient().when(modelService.getRequiredDefaultModel(anyInt())).thenReturn(model);
        lenient().when(modelService.getModel(6L)).thenReturn(model);
        lenient().when(modelService.getChatModel(6L)).thenReturn(chatModel);
        lenient().when(chatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(
                new Generation(new AssistantMessage(modelJson)))));
        lenient().when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("id", 1L, "name", "比亚迪")))
                .thenReturn(List.of(Map.of("id", 100L, "name", "P1", "unit_id", 5L)));
        lenient().when(draftMapper.insert(any(AiSaleOrderDraftDO.class))).thenAnswer(invocation -> {
            AiSaleOrderDraftDO draft = invocation.getArgument(0);
            draft.setId(10L);
            return 1;
        });
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("正常起草：落 AI 草稿态、客户/产品匹配、复用建单校验，不生成正式单")
    void testCreateDraft() {
        AiSaleOrderDraftCreateReqVO reqVO = new AiSaleOrderDraftCreateReqVO();
        reqVO.setContent("给比亚迪下 10 个 P1，单价 100");

        AiSaleOrderDraftRespVO resp = service.createDraft(reqVO, 9500L);

        assertEquals(10L, resp.getId());
        assertEquals(1, resp.getAiDraftFlag());
        assertEquals(0, resp.getStatus());
        assertEquals(1L, resp.getContent().getCustomerId());
        assertEquals(100L, resp.getContent().getItems().get(0).getProductId());
        ArgumentCaptor<ErpSaleOrderSaveReqVO> captor = ArgumentCaptor.forClass(ErpSaleOrderSaveReqVO.class);
        verify(saleOrderService).validateSaleOrderForDraft(captor.capture());
        assertEquals(new BigDecimal("10"), captor.getValue().getItems().get(0).getCount());
        verify(saleOrderService, never()).createSaleOrder(any());
        verify(draftMapper).insert(argThat((AiSaleOrderDraftDO d) -> d.getAiDraftFlag() == 1 && d.getStatus() == 0));
    }

    @Test
    @DisplayName("客户不存在：明确报错，不落草稿")
    void testCreateDraft_customerNotFound() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        AiSaleOrderDraftCreateReqVO reqVO = new AiSaleOrderDraftCreateReqVO();
        reqVO.setContent("给不存在的客户下单");

        ServiceException ex = assertThrows(ServiceException.class, () -> service.createDraft(reqVO, 9500L));
        assertEquals(AI_DRAFT_CUSTOMER_NOT_FOUND.getCode(), ex.getCode());
        verify(draftMapper, never()).insert(any(AiSaleOrderDraftDO.class));
    }

    @Test
    @DisplayName("提交：人工改数量 → diff 记录，创建正式单一次")
    void testSubmit_diffAndCreate() {
        AiSaleOrderDraftDO draft = AiSaleOrderDraftDO.builder().id(10L).userId(9500L).status(0)
                .sourceText("原话").aiDraftFlag(1)
                .draftJson("{\"customerId\":1,\"customerName\":\"比亚迪\",\"remark\":\"AI备注\",\"items\":[{\"productId\":100,\"productName\":\"P1\",\"productUnitId\":5,\"count\":10,\"price\":100}]}")
                .build();
        when(draftMapper.selectById(10L)).thenReturn(draft);
        when(draftMapper.claimSubmit(10L)).thenReturn(1);
        when(saleOrderService.createSaleOrder(any())).thenReturn(99L);

        AiSaleOrderDraftSubmitReqVO reqVO = new AiSaleOrderDraftSubmitReqVO();
        reqVO.setId(10L);
        AiSaleOrderDraftSubmitReqVO.Item item = new AiSaleOrderDraftSubmitReqVO.Item();
        item.setProductId(100L);
        item.setProductUnitId(5L);
        item.setCount(new BigDecimal("20"));
        item.setPrice(new BigDecimal("100"));
        reqVO.setItems(List.of(item));

        AiSaleOrderDraftRespVO.SubmitResult result = service.submitDraft(reqVO, 9500L);

        assertEquals(99L, result.getOrderId());
        assertFalse(result.getDuplicated());
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(draftMapper).markSubmitted(eq(10L), eq(99L), diff.capture());
        assertTrue(diff.getValue().contains("items[0].count"));
        assertTrue(diff.getValue().contains("20"));
    }

    @Test
    @DisplayName("重复提交：已提交草稿直接返回原单号，不再建单")
    void testSubmit_idempotent() {
        AiSaleOrderDraftDO draft = AiSaleOrderDraftDO.builder().id(10L).userId(9500L).status(1)
                .submittedOrderId(99L).draftJson("{\"items\":[]}").build();
        when(draftMapper.selectById(10L)).thenReturn(draft);

        AiSaleOrderDraftSubmitReqVO reqVO = new AiSaleOrderDraftSubmitReqVO();
        reqVO.setId(10L);
        AiSaleOrderDraftRespVO.SubmitResult result = service.submitDraft(reqVO, 9500L);

        assertTrue(result.getDuplicated());
        assertEquals(99L, result.getOrderId());
        verify(saleOrderService, never()).createSaleOrder(any());
    }
}