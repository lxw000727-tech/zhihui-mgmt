package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.EnumMap;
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
 * 本类非线程安全：只由请求线程记账，线程池任务把结果带回来后再由请求线程落账（在飞结果可被安全忽略）。
 */
@Slf4j
@Getter
public final class RetrievalOutcome {

    public static final String STAGE_PERMISSION = "PERMISSION";

    private int attempted;
    private int succeeded;
    private int excluded;
    private final Map<RetrievalInfraCode, Integer> failures = new EnumMap<>(RetrievalInfraCode.class);
    private final List<String> failureNotes = new ArrayList<>();

    /** 记一笔已实际发起的引擎调用 */
    public void record(RouteResult result, String route, Long knowledgeId) {
        switch (result.status()) {
            case OK -> {
                attempted++;
                succeeded++;
            }
            case INFRA_FAILED -> recordFailure(result.infraCode(), route, knowledgeId, result.detail());
            case EXCLUDED -> recordExcluded(route, knowledgeId, result.reason());
        }
    }

    /** 权限校验阶段的 infra 失败：引擎虽未调用，但该库无法判定，不能算作排除项 */
    public void recordPermissionFailure(RetrievalInfraCode infraCode, Long knowledgeId, String detail) {
        recordFailure(infraCode, STAGE_PERMISSION, knowledgeId, detail);
    }

    /** 预算耗尽：该路尚未拿到结果，按超时计 */
    public void recordTimeout(String route, Long knowledgeId, String detail) {
        recordFailure(RetrievalInfraCode.RETRIEVAL_TIMEOUT, route, knowledgeId, detail);
    }

    /** 线程池拒绝：引擎未被调用 */
    public void recordOverloaded(String route, Long knowledgeId) {
        recordFailure(RetrievalInfraCode.RETRIEVAL_OVERLOADED, route, knowledgeId, "pool rejected");
    }

    /** 编排器已预先授权并判定的排除项 */
    public void recordExcluded(String stage, Long knowledgeId, String reason) {
        excluded++;
        log.info("[retrieval][DENY] stage={} knowledge={} reason={}", stage, knowledgeId, reason);
    }

    private void recordFailure(RetrievalInfraCode infraCode, String stage, Long knowledgeId, String detail) {
        attempted++;
        failures.merge(infraCode, 1, Integer::sum);
        failureNotes.add(stage + " knowledge=" + knowledgeId + " code=" + infraCode + " detail=" + detail);
    }

    public boolean hasFailure() {
        return !failures.isEmpty();
    }

    /** 尝试过的引擎调用无一成功 */
    public boolean allAttemptedFailed() {
        return attempted > 0 && succeeded == 0;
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
            log.warn("[retrieval][ERROR] code={} attempted={} succeeded={} excluded={} notes={}",
                    dominant, attempted, succeeded, excluded, failureNotes);
            throw new KnowledgeRetrievalUnavailableException(dominant, summary());
        }
    }

    /** 仅日志用的摘要；对外消息取 ErrorCode.msg，不带任何上游细节 */
    public String summary() {
        return "attempted=" + attempted + " succeeded=" + succeeded + " excluded=" + excluded
                + " failures=" + failures + " notes=" + failureNotes;
    }
}
