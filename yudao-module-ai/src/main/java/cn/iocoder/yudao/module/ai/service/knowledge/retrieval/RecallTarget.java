package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;

import java.util.List;

/**
 * 一个候选库的召回目标。
 *
 * @param knowledge 已通过存在性校验的库
 * @param topK      本路召回上限（启用重排时已乘候选系数）
 */
public record RecallTarget(AiKnowledgeDO knowledge, int topK) {

    /** 诊断模式：vector 仅向量 / keyword 仅关键词 / 空 或 fused 双路 */
    public boolean vectorEnabled(String mode) {
        return !"keyword".equalsIgnoreCase(mode);
    }

    public boolean keywordEnabled(String mode) {
        return !"vector".equalsIgnoreCase(mode);
    }

    /** 本库实际会发起的路名 */
    public List<String> enabledRoutes(String mode) {
        boolean vector = vectorEnabled(mode);
        boolean keyword = keywordEnabled(mode);
        if (vector && keyword) {
            return List.of("VECTOR", "KEYWORD");
        }
        return vector ? List.of("VECTOR") : List.of("KEYWORD");
    }
}
