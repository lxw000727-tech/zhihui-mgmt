package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.InfraCause;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalInfraCode;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalOutcome;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RouteResult;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 指标与安全审计：跨租户探测与真不存在分开计数；UNKNOWN 原因单列（ISSUE-110 对账）。
 */
class KnowledgeSecurityMetricsTest {

    private static KnowledgeSecurityMetrics metrics(SimpleMeterRegistry registry) {
        StaticListableBeanFactory factory = new StaticListableBeanFactory();
        factory.addBean("meterRegistry", registry);
        return new KnowledgeSecurityMetrics(factory.getBeanProvider(io.micrometer.core.instrument.MeterRegistry.class));
    }

    @Test
    @DisplayName("跨租户探测 vs 真不存在：总量含内部细分，且两个专用计数器分开计数")
    void tenantScopeMissIsCountedSeparately() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        KnowledgeSecurityMetrics metrics = metrics(registry);

        metrics.recordDeny(new KnowledgeFilterDeniedException(KnowledgeDenyCode.KB_NOT_FOUND,
                KnowledgeDenyInternalReason.TENANT_SCOPE_MISS, "库在当前租户不存在"), 9506L, 1L, 14L);
        metrics.recordDeny(new KnowledgeFilterDeniedException(KnowledgeDenyCode.KB_NOT_FOUND,
                KnowledgeDenyInternalReason.TRUE_NOT_FOUND, "库在当前租户不存在"), 9506L, 1L, 999999L);
        metrics.recordDeny(new KnowledgeFilterDeniedException(KnowledgeDenyCode.KB_NOT_FOUND,
                KnowledgeDenyInternalReason.TRUE_NOT_FOUND, "库在当前租户不存在"), 9506L, 1L, 888888L);

        assertEquals(1D, registry.get("kb_permission_tenant_scope_miss_total").counter().count());
        assertEquals(2D, registry.get("kb_permission_not_found_total").counter().count());
        // 对外码完全一致：总量里两者都记在 code=KB_NOT_FOUND 下
        assertEquals(3D, registry.get("kb_permission_denied_total")
                .tag("code", "KB_NOT_FOUND").tag("internal_reason", "tenant_scope_miss").counter().count()
                + registry.get("kb_permission_denied_total")
                .tag("code", "KB_NOT_FOUND").tag("internal_reason", "true_not_found").counter().count());
    }

    @Test
    @DisplayName("其它否定码只进总量，不污染跨租户/不存在两个专用计数器")
    void otherDenialsDoNotPolluteDedicatedCounters() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        KnowledgeSecurityMetrics metrics = metrics(registry);

        metrics.recordDeny(new KnowledgeFilterDeniedException(KnowledgeDenyCode.ROLE_UNBOUND, "未绑定"), 9506L, 1L, 14L);
        metrics.recordDeny(new KnowledgeFilterDeniedException(KnowledgeDenyCode.DEPT_NOT_IN_SCOPE, "部门不符"), 9506L, 1L, 14L);

        // 专用计数器未被其它否定码污染
        assertNull(registry.find("kb_permission_tenant_scope_miss_total").counter(),
                "无跨租户探测时不应创建该计数器");
        assertNull(registry.find("kb_permission_not_found_total").counter(),
                "无真不存在时不应创建该计数器");
        assertEquals(2D, registry.get("kb_permission_denied_total").tag("code", "ROLE_UNBOUND")
                .tag("internal_reason", "no_role_binding").counter().count()
                + registry.get("kb_permission_denied_total").tag("code", "DEPT_NOT_IN_SCOPE")
                .tag("internal_reason", "dept_out_of_scope").counter().count());
    }

    @Test
    @DisplayName("UNKNOWN 原因单列：unknown 计数器只统计 UNKNOWN，infra 计数器按码计数")
    void unknownCauseHasItsOwnCounter() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        KnowledgeSecurityMetrics metrics = metrics(registry);

        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(RouteResult.infraFailed(RetrievalInfraCode.INFRA_UNAVAILABLE, InfraCause.UNKNOWN, "milvus"),
                "VECTOR", 3L);
        outcome.record(RouteResult.infraFailed(RetrievalInfraCode.RETRIEVAL_TIMEOUT, InfraCause.TIMEOUT, "slow"),
                "KEYWORD", 3L);
        metrics.recordOutcome(outcome, false);

        assertEquals(1D, registry.get("kb_retrieval_unknown_cause_total").counter().count());
        assertEquals(1D, registry.get("kb_retrieval_infra_failure_total")
                .tag("code", "INFRA_UNAVAILABLE").counter().count());
        assertEquals(1D, registry.get("kb_retrieval_infra_failure_total")
                .tag("code", "RETRIEVAL_TIMEOUT").counter().count());
        assertEquals(1D, registry.get("kb_retrieval_state_total").tag("state", "error").counter().count());
    }

    @Test
    @DisplayName("ALLOW+incomplete 单独计数；DENY 不计 incomplete")
    void incompleteIsCountedOnlyForAllow() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        KnowledgeSecurityMetrics metrics = metrics(registry);

        RetrievalOutcome allowIncomplete = new RetrievalOutcome();
        allowIncomplete.record(RouteResult.ok(java.util.List.of(
                new cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalHit(1L, 1D, 1, "T"))), "VECTOR", 3L);
        allowIncomplete.record(RouteResult.infraFailed(RetrievalInfraCode.RETRIEVAL_TIMEOUT, "slow"), "KEYWORD", 3L);
        metrics.recordOutcome(allowIncomplete, true);

        RetrievalOutcome deny = new RetrievalOutcome();
        deny.recordExcluded(RetrievalOutcome.STAGE_PERMISSION, 3L, KnowledgeDenyCode.ROLE_UNBOUND.code());
        metrics.recordOutcome(deny, false);

        assertEquals(1D, registry.get("kb_retrieval_incomplete_total").counter().count());
        assertEquals(1D, registry.get("kb_retrieval_state_total").tag("state", "allow").counter().count());
        assertEquals(1D, registry.get("kb_retrieval_state_total").tag("state", "deny").counter().count());
    }

    @Test
    @DisplayName("无 MeterRegistry（纯单测/离线）时不抛错，审计日志照常")
    void worksWithoutMeterRegistry() {
        StaticListableBeanFactory factory = new StaticListableBeanFactory();
        KnowledgeSecurityMetrics metrics =
                new KnowledgeSecurityMetrics(factory.getBeanProvider(io.micrometer.core.instrument.MeterRegistry.class));

        assertDoesNotThrow(() -> metrics.recordDeny(new KnowledgeFilterDeniedException(
                KnowledgeDenyCode.KB_NOT_FOUND, KnowledgeDenyInternalReason.TENANT_SCOPE_MISS, "x"), 1L, 1L, 2L));
        assertDoesNotThrow(() -> metrics.recordOutcome(new RetrievalOutcome(), false));
    }
}