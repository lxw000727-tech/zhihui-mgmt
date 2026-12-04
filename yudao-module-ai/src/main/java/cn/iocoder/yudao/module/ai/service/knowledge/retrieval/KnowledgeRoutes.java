package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

/**
 * 一个候选库的两路结果；某路未启用或未拿到结果时为 null。
 *
 * @param vector   向量路结果
 * @param keyword  关键词路结果
 */
public record KnowledgeRoutes(RouteResult vector, RouteResult keyword) {

    public boolean isEmpty() {
        return (vector == null || vector.hits().isEmpty()) && (keyword == null || keyword.hits().isEmpty());
    }
}
