package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 任务 4：服务端状态码细分（关闭 ISSUE-110 的“未知归并”口径）。
 * 状态号来自 milvus-sdk-java 的 ErrorCode 枚举，不解析 message 文本。
 */
class NativeMilvusStatusClassificationTest {

    @Test
    @DisplayName("RateLimit(49) → ENGINE_RATE_LIMITED")
    void rateLimit() {
        assertEquals(RetrievalInfraCode.ENGINE_RATE_LIMITED,
                NativeMilvusRetrievalService.classifyStatus(49));
    }

    @Test
    @DisplayName("PermissionDenied(3) → ENGINE_AUTH_FAILED（下游鉴权，属 infra）")
    void permissionDenied() {
        assertEquals(RetrievalInfraCode.ENGINE_AUTH_FAILED,
                NativeMilvusRetrievalService.classifyStatus(3));
    }

    @Test
    @DisplayName("Illegal*（5/7/8/9/10/11/12/23）→ ENGINE_BAD_RESPONSE")
    void illegalArguments() {
        for (int status : new int[]{5, 7, 8, 9, 10, 11, 12, 23}) {
            assertEquals(RetrievalInfraCode.ENGINE_BAD_RESPONSE,
                    NativeMilvusRetrievalService.classifyStatus(status), "status=" + status);
        }
    }

    @Test
    @DisplayName("连接/未就绪/未知码 → INFRA_UNAVAILABLE")
    void others() {
        assertEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, NativeMilvusRetrievalService.classifyStatus(2));
        assertEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, NativeMilvusRetrievalService.classifyStatus(1));
        assertEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, NativeMilvusRetrievalService.classifyStatus(99999));
    }

    @Test
    @DisplayName("表达式包含统一 filter builder 的三个条件 + 状态")
    void expressionComesFromFilterBuilder() {
        cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO knowledge =
                new cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO()
                        .setId(3L).setDeptScopeMode("ALL").setPermVersion(2L).setIndexedPermVersion(2L);
        AuthorizedKnowledge authorized = new AuthorizedKnowledge(knowledge,
                new cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter(
                        1L, 3L, java.util.Collections.emptySet(), true, 2L));
        NativeMilvusRetrievalService service = new NativeMilvusRetrievalService();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "properties",
                new cn.iocoder.yudao.module.ai.framework.retrieval.MilvusNativeProperties());

        String expr = service.buildExpr(authorized);

        // 原生集合的真实列名（与统一 filter 语义一一对应）
        assertTrue(expr.contains("tenant_id == 1"), expr);
        assertTrue(expr.contains("knowledge_id == 3"), expr);
        assertTrue(expr.contains("perm_version == 2"), expr);
        assertTrue(expr.contains("dept_all == true"), expr);
        assertTrue(expr.contains("status == 0"), expr);
    }
}