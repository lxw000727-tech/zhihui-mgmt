package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import cn.iocoder.yudao.framework.common.util.monitor.TracerUtils;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.InfraCause;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalOutcome;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * 知识库安全审计与指标。
 *
 * <h2>日志侧（独立 logger {@code KB_SECURITY_AUDIT}）</h2>
 * <ul>
 *   <li>级别分工：{@code TENANT_SCOPE_MISS}（越权探测信号）记 <b>WARN</b>；
 *       {@code TRUE_NOT_FOUND} 及其它否定记 <b>INFO</b>；不变量仍走业务 logger 的 ERROR。</li>
 *   <li>必含字段：{@code request_id/trace_id}、{@code tenant_id}、{@code actor}、{@code target_kb_id}（规范化）、
 *       {@code internal_reason}、{@code external_code}、{@code decision=DENY}、{@code query_phase}。</li>
 *   <li>不记 KB 内容、token、任何 payload；所有字段先清洗（去控制字符/换行、限长），防日志注入。</li>
 *   <li>不做采样、不做级别降噪：每条否定恰好一行；若将来接入限流，丢弃必须计入
 *       {@code kb_permission_audit_dropped_total}，禁止静默丢弃（当前实现丢弃恒为 0）。</li>
 * </ul>
 *
 * <h2>指标侧（全量、不采样）</h2>
 * 双计数器即全量口径：{@code kb_permission_denied_total{code,internal_reason}} 为总量，
 * {@code kb_permission_tenant_scope_miss_total} 与 {@code kb_permission_not_found_total} 为细分。
 * 检索侧：{@code kb_retrieval_infra_failure_total{code}}、{@code kb_retrieval_unknown_cause_total}、
 * {@code kb_retrieval_state_total{state}}、{@code kb_retrieval_incomplete_total}。
 */
@Slf4j
@Component
public class KnowledgeSecurityMetrics {

    public static final String AUDIT_LOGGER_NAME = "KB_SECURITY_AUDIT";

    static final String DENIED = "kb_permission_denied_total";
    static final String TENANT_SCOPE_MISS = "kb_permission_tenant_scope_miss_total";
    static final String NOT_FOUND = "kb_permission_not_found_total";
    static final String AUDIT_DROPPED = "kb_permission_audit_dropped_total";
    static final String INFRA_FAILURE = "kb_retrieval_infra_failure_total";
    static final String UNKNOWN_CAUSE = "kb_retrieval_unknown_cause_total";
    static final String STATE = "kb_retrieval_state_total";
    static final String INCOMPLETE = "kb_retrieval_incomplete_total";

    /** 查询阶段：区分读路径授权与写路径变更，便于按阶段统计 */
    public enum QueryPhase {
        READ, WRITE
    }

    private static final Logger SECURITY_AUDIT = LoggerFactory.getLogger(AUDIT_LOGGER_NAME);
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\p{Cntrl}\\p{Cf}]");
    private static final int MAX_FIELD_LENGTH = 128;

    private final MeterRegistry meterRegistry;

    public KnowledgeSecurityMetrics(ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this.meterRegistry = meterRegistryProvider.getIfAvailable();
    }

    /** 读路径否定：查询阶段固定 READ */
    public void recordDeny(KnowledgeFilterDeniedException ex, Long userId, Long tenantId, Long knowledgeId) {
        recordDeny(ex, userId, tenantId, knowledgeId, QueryPhase.READ);
    }

    /** 否定：安全审计日志（一条一行）+ 全量指标 */
    public void recordDeny(KnowledgeFilterDeniedException ex, Long userId, Long tenantId, Long knowledgeId,
                           QueryPhase phase) {
        KnowledgeDenyCode code = ex.getDenyCode();
        KnowledgeDenyInternalReason reason = ex.getInternalReason();
        String line = auditLine(reason, code, userId, tenantId, knowledgeId, phase);
        // 级别分工：越权探测 WARN（需独立告警），其余否定 INFO
        if (reason == KnowledgeDenyInternalReason.TENANT_SCOPE_MISS) {
            SECURITY_AUDIT.warn(line);
        } else {
            SECURITY_AUDIT.info(line);
        }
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

    /**
     * 结构化审计行。字段顺序固定，值全部清洗：去控制字符（防换行/ANSI 注入）、限长、
     * 空值写 {@code -}；不含 KB 内容、token、query 文本等 payload。
     */
    static String auditLine(KnowledgeDenyInternalReason reason, KnowledgeDenyCode code, Long userId,
                            Long tenantId, Long knowledgeId, QueryPhase phase) {
        String traceId = safe(TracerUtils.getTraceId());
        return "event=KB_PERMISSION_DENY"
                + " decision=DENY"
                + " request_id=" + traceId
                + " trace_id=" + traceId
                + " tenant_id=" + id(tenantId)
                + " actor=" + actor(userId)
                + " target_kb_id=" + id(knowledgeId)
                + " internal_reason=" + reason.metricTag()
                + " external_code=" + safe(code.code())
                + " query_phase=" + phase.name();
    }

    /** 规范化目标库 id：只接受正整数，其余统一 invalid（不接受原始字符串，避免注入与高基数） */
    private static String id(Long id) {
        return id == null || id <= 0 ? "-" : String.valueOf(id);
    }

    private static String actor(Long userId) {
        return userId == null || userId <= 0 ? "anonymous" : String.valueOf(userId);
    }

    /** 字符串字段清洗：控制字符替换为下划线、限长；空值写 {@code -} */
    static String safe(String value) {
        if (value == null || value.isEmpty()) {
            return "-";
        }
        String cleaned = CONTROL_CHARS.matcher(value).replaceAll("_");
        return cleaned.length() > MAX_FIELD_LENGTH ? cleaned.substring(0, MAX_FIELD_LENGTH) : cleaned;
    }

    /** 检索结果：状态 + infra 故障（UNKNOWN 原因单列），全量不采样 */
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
            if (cause == InfraCause.UNKNOWN) {
                meterRegistry.counter(UNKNOWN_CAUSE).increment(count);
            }
        });
    }

    /** 日志侧限流丢弃计数（当前实现不丢，恒为 0；预留以便接入限流时合规） */
    public void recordAuditDropped(int dropped) {
        if (meterRegistry != null && dropped > 0) {
            meterRegistry.counter(AUDIT_DROPPED).increment(dropped);
        }
    }
}