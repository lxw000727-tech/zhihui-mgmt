package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 请求级三态账本：按“引擎调用”逐笔记账，裁决 ALLOW / DENY / ERROR。
 *
 * <pre>
 * 无 infra 失败                         → ALLOW（有结果）或 DENY（全为排除项/正常无命中）
 * 有 infra 失败，且至少一路成功并有结果   → ALLOW + incomplete=true
 * 有 infra 失败，尝试过的路全部失败       → ERROR(infra_code)
 * 有 infra 失败，部分成功但没有任何结果   → ERROR(infra_code)：无法证明“确实无匹配”，不伪装空结果
 * </pre>
 * 排除项（权限/版本）只计入 {@link #excluded}，永不计入失败与超时。
 *
 * <p>ERROR 的对外信息（partial_failure）：失败源数 {@link #failedSources()}、
 * 成功但为空的源数 {@link #emptySucceededSources()}、是否可重试、原因维度计数；
 * 客户端不得把 ERROR 转成空列表，服务端响应带 {@code Cache-Control: no-store}。
 *
 * <p>本类非线程安全：只由请求线程记账，线程池任务把结果带回来后再由请求线程落账。
 */
@Slf4j
@Getter
public final class RetrievalOutcome {

    public static final String STAGE_PERMISSION = "PERMISSION";

    /** 实际发起的引擎调用数（成功 + 失败） */
    private int attempted;
    /** 成功的调用数（含返回空结果的调用） */
    private int succeeded;
    /** 成功但返回空结果的调用数 */
    private int emptySucceeded;
    /** 排除项数（权限/版本），不计入 attempted */
    private int excluded;
    private final Map<RetrievalInfraCode, Integer> failures = new EnumMap<>(RetrievalInfraCode.class);
    private final Map<InfraCause, Integer> causes = new EnumMap<>(InfraCause.class);
    private final List<String> failureNotes = new ArrayList<>();

    /** 记一笔已实际发起的引擎调用 */
    public void record(RouteResult result, String route, Long knowledgeId) {
        switch (result.status()) {
            case OK -> {
                attempted++;
                succeeded++;
                if (result.hits().isEmpty()) {
                    emptySucceeded++;
                }
            }
            case INFRA_FAILED -> recordFailure(result.infraCode(), result.cause(), route, knowledgeId, result.detail());
            case EXCLUDED -> recordExcluded(route, knowledgeId, result.reason());
        }
    }

    /** 权限校验阶段的 infra 失败：引擎虽未调用，但该库无法判定，不能算作排除项 */
    public void recordPermissionFailure(RetrievalInfraCode infraCode, Long knowledgeId, String detail) {
        recordFailure(infraCode, infraCode.getDefaultCause(), STAGE_PERMISSION, knowledgeId, detail);
    }

    public void recordPermissionFailure(Classification classification, Long knowledgeId, String detail) {
        recordFailure(classification.code(), classification.cause(), STAGE_PERMISSION, knowledgeId, detail);
    }

    /** 预算耗尽：该路尚未拿到结果，按超时计 */
    public void recordTimeout(String route, Long knowledgeId, String detail) {
        recordFailure(RetrievalInfraCode.RETRIEVAL_TIMEOUT, InfraCause.TIMEOUT, route, knowledgeId, detail);
    }

    /** 线程池拒绝：引擎未被调用 */
    public void recordOverloaded(String route, Long knowledgeId) {
        recordFailure(RetrievalInfraCode.RETRIEVAL_OVERLOADED, InfraCause.OVERLOADED, route, knowledgeId,
                "pool rejected");
    }

    /** 编排器已预先授权并判定的排除项 */
    public void recordExcluded(String stage, Long knowledgeId, String reason) {
        excluded++;
        log.info("[retrieval][DENY] stage={} knowledge={} reason={}", stage, knowledgeId, reason);
    }

    private void recordFailure(RetrievalInfraCode infraCode, InfraCause cause, String stage, Long knowledgeId,
                               String detail) {
        attempted++;
        failures.merge(infraCode, 1, Integer::sum);
        causes.merge(cause == null ? InfraCause.UNKNOWN : cause, 1, Integer::sum);
        failureNotes.add(stage + " knowledge=" + knowledgeId + " code=" + infraCode
                + " cause=" + (cause == null ? InfraCause.UNKNOWN : cause) + " detail=" + detail);
    }

    public boolean hasFailure() {
        return !failures.isEmpty();
    }

    /** 尝试过的引擎调用无一成功 */
    public boolean allAttemptedFailed() {
        return attempted > 0 && succeeded == 0;
    }

    /** 失败源数（= 所有 infra 失败的调用数） */
    public int failedSources() {
        return failures.values().stream().mapToInt(Integer::intValue).sum();
    }

    /** 成功但为空的源数 */
    public int emptySucceededSources() {
        return emptySucceeded;
    }

    /** Bean 风格别名（测试与异常构造复用） */
    public int getEmptySucceededSources() {
        return emptySucceeded;
    }

    /** 多类故障并存时对外只暴露一个码：按 {@link RetrievalInfraCode} 声明顺序取第一个（不可重试在前） */
    public RetrievalInfraCode dominantCode() {
        for (RetrievalInfraCode code : RetrievalInfraCode.values()) {
            if (failures.containsKey(code)) {
                return code;
            }
        }
        return null;
    }

    /** 对外只报一个码时配套的原因：取该码下出现次数最多的原因 */
    public InfraCause dominantCause() {
        RetrievalInfraCode code = dominantCode();
        if (code == null) {
            return null;
        }
        // 失败明细里记录了每个调用的 cause；按码过滤后统计
        Map<InfraCause, Integer> byCode = new EnumMap<>(InfraCause.class);
        for (String note : failureNotes) {
            if (!note.contains("code=" + code)) {
                continue;
            }
            for (InfraCause cause : InfraCause.values()) {
                if (note.contains("cause=" + cause)) {
                    byCode.merge(cause, 1, Integer::sum);
                }
            }
        }
        return byCode.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(code.getDefaultCause());
    }

    /** 是否可重试：码与原因都可重试才为 true；UNKNOWN 原因一律不承诺自动重试 */
    public boolean retryable() {
        RetrievalInfraCode code = dominantCode();
        if (code == null) {
            return false;
        }
        InfraCause cause = dominantCause();
        return code.isRetryable() && (cause == null || cause.isRetryable());
    }

    /** 调用方在拿到全部结果后调用 {@link #assertServicable} 通过时，true 表示“结果不完整” */
    public boolean isIncomplete() {
        return hasFailure();
    }

    /**
     * 三态裁决：无失败直接返回（ALLOW/DENY）；否则仅当“至少一路成功且有结果”才放行为 ALLOW+incomplete，
     * 其余一律抛 {@link KnowledgeRetrievalUnavailableException}（ERROR）。
     */
    public void assertServicable(boolean hasResults) {
        if (!hasFailure()) {
            return;
        }
        if (!hasResults || allAttemptedFailed()) {
            RetrievalInfraCode dominant = dominantCode();
            log.warn("[retrieval][ERROR] code={} cause={} attempted={} succeeded={} emptySucceeded={} excluded={} notes={}",
                    dominant, dominantCause(), attempted, succeeded, emptySucceeded, excluded, failureNotes);
            throw new KnowledgeRetrievalUnavailableException(dominant, summary(),
                    failedSources(), emptySucceeded, dominantCause(), retryable());
        }
    }

    /** 仅日志用的摘要；对外消息取 ErrorCode.msg，不带任何上游细节 */
    public String summary() {
        return "attempted=" + attempted + " succeeded=" + succeeded + " emptySucceeded=" + emptySucceeded
                + " excluded=" + excluded + " failures=" + failures + " causes=" + causes + " notes=" + failureNotes;
    }

    /** 按码统计（指标用，保持不变异） */
    public Map<RetrievalInfraCode, Integer> failureCounts() {
        return new LinkedHashMap<>(failures);
    }
}