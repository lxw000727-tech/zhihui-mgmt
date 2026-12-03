package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;

import java.util.List;

/**
 * 单路知识检索。
 *
 * 两路实现：{@link VectorRetrievalService}（向量召回）与 {@link KeywordRetrievalService}（FULLTEXT 关键词召回）。
 */
public interface RetrievalService {

    /**
     * @param knowledge 知识库（含 embedding 模型、topK、阈值）
     * @param query     用户问题
     * @param topK      本路返回上限
     * @return 按本路相关性降序的命中
     */
    List<RetrievalHit> retrieve(AiKnowledgeDO knowledge, String query, int topK);

    /**
     * 路标识，用于日志与验收
     */
    String route();
}