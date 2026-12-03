package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

/**
 * 单路/融合检索命中项。
 *
 * @param segmentId 段落编号
 * @param score     该路原始分数（融合后为 RRF 分数）
 * @param rank      该路内排名，从 1 开始
 * @param route     来源：VECTOR / KEYWORD / RRF
 */
public record RetrievalHit(Long segmentId, double score, int rank, String route) {
}