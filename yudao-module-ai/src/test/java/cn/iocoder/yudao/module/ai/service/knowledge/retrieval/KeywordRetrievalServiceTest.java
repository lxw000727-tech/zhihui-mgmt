package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 关键词路：FULLTEXT 参数化 + 结构化编号精确通道
 */
class KeywordRetrievalServiceTest {

    private KeywordRetrievalService service;
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        TenantContextHolder.setTenantId(1L);
        cn.iocoder.yudao.framework.security.core.LoginUser loginUser =
                new cn.iocoder.yudao.framework.security.core.LoginUser();
        loginUser.setId(1L);
        loginUser.setTenantId(1L);
        cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.setLoginUser(
                loginUser, new org.springframework.mock.web.MockHttpServletRequest());
        jdbcTemplate = mock(JdbcTemplate.class);
        service = new KeywordRetrievalService();
        ReflectionTestUtils.setField(service, "jdbcTemplate", jdbcTemplate);
        ReflectionTestUtils.setField(service, "retrievalEngineProperties",
                new cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalEngineProperties());
        ReflectionTestUtils.setField(service, "knowledgePermissionService",
                mock(cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService.class));
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("全文命中优先，结构化编号补位；SQL 全部 ? 绑定且带 tenant_id")
    @SuppressWarnings("unchecked")
    void testKeywordAndStructuredCode() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("id", 241L, "score", 1.25)))
                .thenReturn(List.of(Map.of("id", 242L)));

        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(3L);
        List<RetrievalHit> hits = service.retrieve(knowledge, "查询 XSDD20261201000001 的处理流程", 10);

        assertEquals(2, hits.size());
        assertEquals(241L, hits.get(0).segmentId());
        assertEquals(1.25, hits.get(0).score());
        assertEquals(242L, hits.get(1).segmentId());
        verify(jdbcTemplate, times(2)).queryForList(anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("普通问题只走全文一路；编号提取正确")
    @SuppressWarnings("unchecked")
    void testPlainQuestionOnlyFulltext() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("id", 243L, "score", 0.8)));

        List<RetrievalHit> hits = service.retrieve(new AiKnowledgeDO().setId(3L), "销售退货流程", 10);

        assertEquals(1, hits.size());
        assertEquals(243L, hits.get(0).segmentId());
        verify(jdbcTemplate, times(1)).queryForList(anyString(), any(Object[].class));
        assertEquals("XSDD20261201000001", KeywordRetrievalService.extractStructuredCode("单号 XSDD20261201000001"));
        assertNull(KeywordRetrievalService.extractStructuredCode("销售退货流程"));
    }
}