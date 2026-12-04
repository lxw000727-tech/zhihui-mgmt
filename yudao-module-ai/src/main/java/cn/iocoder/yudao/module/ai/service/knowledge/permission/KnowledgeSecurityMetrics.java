package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalOutcome;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 知识库安全审计与指标。
 *
 * <p>安全审计：独立 logger {@code KB_SECURITY_AUDIT}，每行结构化输出（event/code/internal_reason/user/tenant/knowledge）。
 * 之所以走日志而非 DB 行：否定路径的副作用预算为零写入，若每次探测都落库，攻击者可用伪造库 id 打爆审计表。
 *
 * <p>指标（Prometheus）：
 * <ul>
 *   <li>{@code kb_permission_denied_total{code,internal_reason}}：否定总量，含内部细分</li>
 *   <li>{@code kb_permission_tenant_scope_miss_total} / {@code kb_permission_not_found_total}：
 *       跨租户探测与真不存在**分开计数**（前者应独立告警）</li>
 *   <li>{@code kb_retrieval_infra_failure_total{code,cause}}：infra 故障，UNKNOWN 原因单列</li>
 *   <li>{@code kb_retrieval_unknown_cause_total}：封装丢类型的未知故障（ISSUE-110 对账用）</li>
 *   <li>{@code kb_retrieval_state_total{state}}：ALLOW/DENY/ERROR</li>
 *   <li>{@code kb_retrieval_incomplete_total}：ALLOW 但结果不完整</li>
 * </ul>
 */
@Slf4j
@Component
public class KnowledgeSecurityMetrics {

    static final String DENIED = "kb_permission_denied_total";
    static final String TENANT_SCOPE_MISS = "kb_permission_tenant_scope_miss_total";
    static final String NOT_FOUND = "kb_permission_not_found_total";
    static final String INFRA_FAILURE = "kb_retrieval_infra_failure_total";
    static final String UNKNOWN_CAUSE = "kb_retrieval_unknown_cause_total";
    static final String STATE = "kb_retrieval_state_total";
    static final String INCOMPLETE = "kb_retrieval_incomplete_total";

    private static final Logger SECURITY_AUDIT = LoggerFactory.getLogger("KB_SECURITY_AUDIT");

    private final MeterRegistry meterRegistry;

    public KnowledgeSecurityMetrics(ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this.meterRegistry = meterRegistryProvider.getIfAvailable();
    }

    /** 否定：安全审计日志 + 指标（含内部细分） */
    public void recordDeny(KnowledgeFilterDeniedException ex, Long userId, Long tenantId, Long knowledgeId) {
        KnowledgeDenyCode code = ex.getDenyCode();
        KnowledgeDenyInternalReason reason = ex.getInternalReason();
        SECURITY_AUDIT.warn("event=KB_PERMISSION_DENY code={} internal_reason={} level={} user={} tenant={} knowledge={}",
                code.code(), reason.metricTag(), code.logLevel(), userId, tenantId, knowledgeId);
        if (meterRegistry == null) {
            return;
        }
        meterRegistry.counter(DENIED, "code", code.code(), "internal_reason", reason.metricTag()).increment();
        switch (reason) {
            case TENANT_SCOPE_MISS -> meterRegistry.counter(TENANT_SCOPE_MISS).increment();
            case TRUE_NOT_FOUND -> meterRegistry.counter(NOT_FOUND).increment();
            default -> {
            }
        }
    }

    /** 检索结果：状态 + infra 故障原因（UNKNOWN 单列） */
    public void recordOutcome(RetrievalOutcome outcome, boolean hasResults) {
        if (meterRegistry == null) {
            return;
        }
        String state = !outcome.hasFailure()
                ? (hasResults ? "allow" : "deny")
                : (hasResults && !outcome.allAttemptedFailed() ? "allow" : "error");
        meterRegistry.counter(STATE, "state", state).increment();
        if (outcome.isIncomplete()) {
            meterRegistry.counter(INCOMPLETE).increment();
        }
        outcome.failureCounts().forEach((code, count) -> {
            for (int i = 0; i < count; i++) {
                meterRegistry.counter(INFRA_FAILURE, "code", code.name()).increment();
            }
        });
        outcome.getCauses().forEach((cause, count) -> {
            if (cause == cn.iocoder.yudao.module.ai.service.knowledge.retrieval.InfraCause.UNKNOWN) {
                meterRegistry.counter(UNKNOWN_CAUSE).increment(count);
            }
        });
    }
}