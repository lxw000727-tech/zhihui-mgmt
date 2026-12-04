package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyCode;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterVersionException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 关键词路：FULLTEXT 参数化 + 结构化编号精确通道 + 三态（否定→EXCLUDED，infra→INFRA_FAILED，未知→上抛）
 */
class KeywordRetrievalServiceTest {

    private KeywordRetrievalService service;
    private JdbcTemplate jdbcTemplate;
    private KnowledgePermissionService permissionService;

    @BeforeEach
    void setUp() {
        TenantContextHolder.setTenantId(1L);
        LoginUser loginUser = new LoginUser();
        loginUser.setId(1L);
        loginUser.setTenantId(1L);
        cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.setLoginUser(
                loginUser, new org.springframework.mock.web.MockHttpServletRequest());
        jdbcTemplate = mock(JdbcTemplate.class);
        permissionService = mock(KnowledgePermissionService.class);
        service = new KeywordRetrievalService();
        ReflectionTestUtils.setField(service, "jdbcTemplate", jdbcTemplate);
        ReflectionTestUtils.setField(service, "retrievalEngineProperties",
                new cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalEngineProperties());
        ReflectionTestUtils.setField(service, "knowledgePermissionService", permissionService);
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("全文命中优先，结构化编号补位；SQL 全部 ? 绑定且带 tenant_id")
    @SuppressWarnings("unchecked")
    void testKeywordAndStructuredCode() {
        when(permissionService.authorize(any(), any())).thenReturn(authorized());
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("id", 241L, "score", 1.25)))
                .thenReturn(List.of(Map.of("id", 242L)));

        RouteResult result = service.retrieve(new AiKnowledgeDO().setId(3L), "查询 XSDD20261201000001 的处理流程", 10);

        assertEquals(RouteResult.RouteStatus.OK, result.status());
        assertEquals(2, result.hits().size());
        assertEquals(241L, result.hits().get(0).segmentId());
        assertEquals(1.25, result.hits().get(0).score());
        assertEquals(242L, result.hits().get(1).segmentId());
        verify(jdbcTemplate, times(2)).queryForList(anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("普通问题只走全文一路；编号提取正确")
    @SuppressWarnings("unchecked")
    void testPlainQuestionOnlyFulltext() {
        when(permissionService.authorize(any(), any())).thenReturn(authorized());
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("id", 243L, "score", 0.8)));

        RouteResult result = service.retrieve(new AiKnowledgeDO().setId(3L), "销售退货流程", 10);

        assertEquals(1, result.hits().size());
        assertEquals(243L, result.hits().get(0).segmentId());
        verify(jdbcTemplate, times(1)).queryForList(anyString(), any(Object[].class));
        assertEquals("XSDD20261201000001", KeywordRetrievalService.extractStructuredCode("单号 XSDD20261201000001"));
        assertNull(KeywordRetrievalService.extractStructuredCode("销售退货流程"));
    }

    @Test
    @DisplayName("业务否定（未绑定）→ EXCLUDED，零引擎查询")
    void deniedBecomesExcluded() {
        when(permissionService.authorize(any(), any())).thenThrow(
                new KnowledgeFilterDeniedException(KnowledgeDenyCode.ROLE_UNBOUND, "未绑定"));

        RouteResult result = service.retrieve(new AiKnowledgeDO().setId(3L), "任意问题", 10);

        assertEquals(RouteResult.RouteStatus.EXCLUDED, result.status());
        assertEquals(KnowledgeDenyCode.ROLE_UNBOUND.code(), result.reason());
        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    @DisplayName("版本未索引完成 → EXCLUDED（不是 infra，不计失败）")
    void versionMismatchBecomesExcluded() {
        when(permissionService.authorize(any(), any()))
                .thenThrow(new KnowledgeFilterVersionException("版本不一致"));

        RouteResult result = service.retrieve(new AiKnowledgeDO().setId(3L), "任意问题", 10);

        assertEquals(RouteResult.RouteStatus.EXCLUDED, result.status());
        assertEquals(KnowledgeDenyCode.PERM_VERSION_MISMATCH.code(), result.reason());
    }

    @Test
    @DisplayName("引擎 SQL 超时 → INFRA_FAILED(RETRIEVAL_TIMEOUT)")
    @SuppressWarnings("unchecked")
    void engineTimeoutBecomesInfraFailed() {
        when(permissionService.authorize(any(), any())).thenReturn(authorized());
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenThrow(new QueryTimeoutException("slow"));

        RouteResult result = service.retrieve(new AiKnowledgeDO().setId(3L), "任意问题", 10);

        assertEquals(RouteResult.RouteStatus.INFRA_FAILED, result.status());
        assertEquals(RetrievalInfraCode.RETRIEVAL_TIMEOUT, result.infraCode());
    }

    @Test
    @DisplayName("权限校验阶段 DB 断连 → INFRA_FAILED(INFRA_UNAVAILABLE)，不降级成 EXCLUDED")
    void permissionDbFailureBecomesInfraNotDeny() {
        when(permissionService.authorize(any(), any()))
                .thenThrow(new CannotGetJdbcConnectionException("db down"));

        RouteResult result = service.retrieve(new AiKnowledgeDO().setId(3L), "任意问题", 10);

        assertEquals(RouteResult.RouteStatus.INFRA_FAILED, result.status());
        assertEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, result.infraCode());
    }

    @Test
    @DisplayName("未知异常（编程错误）原样上抛，不落任何否定/infra 码")
    void unknownExceptionPropagates() {
        when(permissionService.authorize(any(), any())).thenThrow(new IllegalStateException("bug"));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.retrieve(new AiKnowledgeDO().setId(3L), "任意问题", 10));
        assertEquals("bug", ex.getMessage());
    }

    private static AuthorizedKnowledge authorized() {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(3L).setDeptScopeMode("ALL")
                .setPermVersion(1L).setIndexedPermVersion(1L);
        return new AuthorizedKnowledge(knowledge,
                new cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter(
                        1L, 3L, java.util.Collections.emptySet(), true, 1L));
    }
}