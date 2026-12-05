package cn.iocoder.yudao.module.ai.service.knowledge;

import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyCode;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * ISSUE-107：候选库由服务端按权限枚举。
 *
 * <p>核心口径：前端/角色配置传来的 id **只作意愿过滤**——
 * 不存在的库、未授权的库都**静默剔除**（不抛错、不暴露存在性），只剩授权库参与召回。
 */
class KnowledgeCandidateEnumerationTest {

    private AiKnowledgeSegmentServiceImpl service;
    private AiKnowledgeService knowledgeService;
    private KnowledgePermissionService permissionService;

    @BeforeAll
    static void login() {
        LoginUser user = new LoginUser();
        user.setId(9506L);
        user.setTenantId(1L);
        SecurityFrameworkUtils.setLoginUser(user, new MockHttpServletRequest());
    }

    @AfterAll
    static void logout() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void setUp() {
        service = new AiKnowledgeSegmentServiceImpl();
        knowledgeService = mock(AiKnowledgeService.class);
        permissionService = mock(KnowledgePermissionService.class);
        ReflectionTestUtils.setField(service, "knowledgeService", knowledgeService);
        ReflectionTestUtils.setField(service, "knowledgePermissionService", permissionService);
        // 放一个「什么都没召回」的编排器替身：本用例只关心候选库筛选，不关心召回细节
        cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRecallOrchestrator orchestrator =
                mock(cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRecallOrchestrator.class);
        when(orchestrator.recall(any(), any(), any())).thenReturn(
                new cn.iocoder.yudao.module.ai.service.knowledge.retrieval.DualRouteRecall(
                        java.util.Map.of(), new cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalOutcome()));
        ReflectionTestUtils.setField(service, "recallOrchestrator", orchestrator);
        ReflectionTestUtils.setField(service, "securityMetrics",
                mock(cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeSecurityMetrics.class));
    }

    @Test
    @DisplayName("不存在的库 id：静默剔除，不抛「知识库不存在」")
    void missingKnowledgeIsDroppedSilently() {
        when(knowledgeService.getKnowledge(999L)).thenReturn(null);

        var result = service.searchKnowledgeSegments(List.of(999L), "客户原单怎么登记");

        assertTrue(result.getSegments() == null || result.getSegments().isEmpty());
        verify(permissionService, never()).authorize(any(), any());
    }

    @Test
    @DisplayName("停用的库：按越权处理并剔除")
    void disabledKnowledgeIsDropped() {
        AiKnowledgeDO disabled = knowledge(4L);
        disabled.setStatus(CommonStatusEnum.DISABLE.getStatus());
        when(knowledgeService.getKnowledge(4L)).thenReturn(disabled);

        var result = service.searchKnowledgeSegments(List.of(4L), "合同适用范围");

        assertTrue(result.getSegments() == null || result.getSegments().isEmpty());
        verify(permissionService, never()).authorize(any(), any());
    }

    @Test
    @DisplayName("越权库（authorize 抛 Denied）：剔除后不影响其它库")
    void unauthorizedKnowledgeIsDroppedOthersSurvive() {
        AiKnowledgeDO allowed = knowledge(3L);
        AiKnowledgeDO denied = knowledge(5L);
        when(knowledgeService.getKnowledge(3L)).thenReturn(allowed);
        when(knowledgeService.getKnowledge(5L)).thenReturn(denied);
        when(permissionService.authorize(eq(allowed), any())).thenAnswer(inv ->
                new cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge(allowed,
                        new cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter(
                                1L, 3L, java.util.Set.of(), true, 1L)));
        when(permissionService.authorize(eq(denied), any())).thenThrow(
                new KnowledgeFilterDeniedException(KnowledgeDenyCode.ROLE_UNBOUND,
                        cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyInternalReason
                                .TRUE_NOT_FOUND, "未绑定角色"));

        // 只断言「没有因越权库而整体失败」，以及越权库被剔除（授权库仍进入编排）
        assertDoesNotThrow(() -> service.searchKnowledgeSegments(List.of(3L, 5L), "客户原单"));
        verify(permissionService).authorize(eq(allowed), any());
        verify(permissionService).authorize(eq(denied), any());
    }

    private AiKnowledgeDO knowledge(Long id) {
        return new AiKnowledgeDO().setId(id).setName("kb-" + id).setStatus(CommonStatusEnum.ENABLE.getStatus())
                .setEmbeddingModelId(3L).setDeptScopeMode("ALL").setPermVersion(1L).setIndexedPermVersion(1L);
    }

}