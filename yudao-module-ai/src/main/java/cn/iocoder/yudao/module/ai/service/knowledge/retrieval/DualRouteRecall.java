package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import java.util.Map;

/**
 * 多库双路召回的返回：每库两路结果 + 请求级三态账本。
 *
 * @param routes   按 knowledgeId 索引；被权限/版本排除的库不在其中（只计入 outcome.excluded）
 * @param outcome  三态账本，由调用方在汇总结果后执行 {@link RetrievalOutcome#assertServicable(boolean)}
 */
public record DualRouteRecall(Map<Long, KnowledgeRoutes> routes, RetrievalOutcome outcome) {
}
