package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterInvariantException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeInvariantCode;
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
 * 无 infra 失败                          → ALLOW（有结果）或 DENY（全为排除项/正常无命中）
 * 有 infra 失败，且至少一路成功并有结果    → ALLOW + incomplete=true
 * 有 infra 失败，尝试过的路全部失败        → ERROR(infra_code)
 * 有 infra 失败，部分成功但没有任何结果    → ERROR(infra_code)：无法证明“确实无匹配”，不伪装空结果
 * 存在不变量（如 CONCURRENT_MODIFICATION）→ 无论是否有结果一律 ERROR（fail-closed），不可自动重试
 * </pre>
 * 排除项（权限/版本）只计入 {@link #excluded}，永不计入失败与超时。
 *
 * <p>失败键为<b>类型化</b> {@link FailureKey}：infra 键 = (码, 原因)，不变量键 = 不变量码；
 * 任何判定都不得解析 {@link #failureNotes()} 文本。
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

    /** 类型化失败键：infra（码+原因）或不变量（不变量码），同表计数、码值互不复用 */
    public sealed interface FailureKey permits InfraKey, InvariantKey {
    }

    /** infra 失败键 */
    public record InfraKey(RetrievalInfraCode code, InfraCause cause) implements FailureKey {
    }

    /**
     * 不变量失败键，例如 {@link KnowledgeInvariantCode#CONCURRENT_MODIFICATION}。
     * 语义固定：<b>不可自动重试、fail-closed、由上层显式重读</b>后再决定是否重试。
     */
    public record InvariantKey(KnowledgeInvariantCode code) implements FailureKey {
    }

    private final List<String> failureNotes = new ArrayList<>();
    private final Map<RetrievalInfraCode, Integer> failures = new EnumMap<>(RetrievalInfraCode.class);
    private final Map<InfraCause, Integer> causes = new EnumMap<>(InfraCause.class);
    /** (code, cause) / invariant → 次数：类型化键记账，禁止回头解析日志文本 */
    private final Map<FailureKey, Integer> failureKeys = new LinkedHashMap<>();
    /** 触发过的不变量（fail-closed 依据，按出现顺序） */
    private final List<KnowledgeInvariantCode> blockingInvariants = new ArrayList<>();
    /** 实际发起的引擎调用数（成功 + 失败） */
    private int attempted;
    /** 成功的调用数（含返回空结果的调用） */
    private int succeeded;
    /** 成功但返回空结果的调用数 */
    private int emptySucceeded;
    /** 排除项数（权限/版本），不计入 attempted */
    private int excluded;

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

    /**
     * 记录不变量失败（如并发修改）：fail-closed，不计入 infra 失败源，但参与重试聚合——
     * 只要存在不变量失败，整体 {@link #retryable()} 必为 false。
     */
    public void recordInvariantFailure(KnowledgeInvariantCode invariantCode, String stage, Long knowledgeId) {
        blockingInvariants.add(invariantCode);
        failureKeys.merge(new InvariantKey(invariantCode), 1, Integer::sum);
        log.error("[retrieval][INVARIANT] stage={} knowledge={} (内部码不对外)", stage, knowledgeId);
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
        InfraCause effectiveCause = cause == null ? InfraCause.UNKNOWN : cause;
        failures.merge(infraCode, 1, Integer::sum);
        causes.merge(effectiveCause, 1, Integer::sum);
        failureKeys.merge(new InfraKey(infraCode, effectiveCause), 1, Integer::sum);
        // notes 仅供人工排障；任何逻辑判定都不得解析它
        failureNotes.add(stage + " knowledge=" + knowledgeId + " code=" + infraCode
                + " cause=" + effectiveCause + " detail=" + detail);
    }

    public boolean hasFailure() {
        return !failures.isEmpty();
    }

    /** 是否存在 fail-closed 的不变量失败 */
    public boolean hasBlockingInvariant() {
        return !blockingInvariants.isEmpty();
    }

    /** 尝试过的引擎调用无一成功 */
    public boolean allAttemptedFailed() {
        return attempted > 0 && succeeded == 0;
    }

    /** 失败源数（= 所有 infra 失败的调用数；不变量不计源） */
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

    /** 对外只报一个码时配套的原因：在该码的 (code,cause) 计数里取最大值，绝不解析日志文本 */
    public InfraCause dominantCause() {
        RetrievalInfraCode code = dominantCode();
        if (code == null) {
            return null;
        }
        InfraCause best = null;
        int bestCount = -1;
        for (Map.Entry<FailureKey, Integer> entry : failureKeys.entrySet()) {
            if (!(entry.getKey() instanceof InfraKey key) || key.code() != code) {
                continue;
            }
            if (entry.getValue() > bestCount) {
                best = key.cause();
                bestCount = entry.getValue();
            }
        }
        return best == null ? code.getDefaultCause() : best;
    }

    /**
     * 是否可重试：<b>按全部失败计数聚合</b>，固定优先级“不可重试优先”——
     * 只要有一笔失败属于不可重试（infra 码/原因不可重试，或存在不变量失败如并发修改），整体即不可重试。
     * 不由 dominantCause 推导：对外只报一个码/原因，但重试决策必须看全量。
     */
    public boolean retryable() {
        if (failureKeys.isEmpty()) {
            return false;
        }
        for (Map.Entry<FailureKey, Integer> entry : failureKeys.entrySet()) {
            if (entry.getValue() <= 0) {
                continue;
            }
            if (entry.getKey() instanceof InvariantKey) {
                return false; // 不变量一律不可自动重试，由上层显式重读
            }
            InfraKey key = (InfraKey) entry.getKey();
            if (!key.code().isRetryable() || !key.cause().isRetryable()) {
                return false;
            }
        }
        return true;
    }

    /** 调用方在拿到全部结果后调用 {@link #assertServicable} 通过时，true 表示“结果不完整” */
    public boolean isIncomplete() {
        return hasFailure();
    }

    /**
     * 三态裁决：不变量失败一律 ERROR（fail-closed，即使有结果也不放行）；
     * 无 infra 失败直接返回（ALLOW/DENY）；否则仅当“至少一路成功且有结果”才放行为 ALLOW+incomplete。
     */
    public void assertServicable(boolean hasResults) {
        if (hasBlockingInvariant()) {
            KnowledgeInvariantCode code = blockingInvariants.get(0);
            log.error("[retrieval][ERROR][INVARIANT] attempted={} succeeded={} excluded={} notes={}",
                    attempted, succeeded, excluded, failureNotes);
            // 对外消息固定文案，不带内部码名
            throw new KnowledgeFilterInvariantException(code, "检索期间出现不变量失败，已 fail-closed");
        }
        if (!hasFailure()) {
            return;
        }
        if (!hasResults || allAttemptedFailed()) {
            RetrievalInfraCode dominant = dominantCode();
            log.warn("[retrieval][ERROR] code={} cause={} attempted={} succeeded={} emptySucceeded={} excluded={} "
                            + "notes={}", dominant, dominantCause(), attempted, succeeded, emptySucceeded, excluded,
                    failureNotes);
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

    /** 按 (code,cause) / invariant 统计（指标与重试决策用） */
    public Map<FailureKey, Integer> failureKeyCounts() {
        return new LinkedHashMap<>(failureKeys);
    }
}