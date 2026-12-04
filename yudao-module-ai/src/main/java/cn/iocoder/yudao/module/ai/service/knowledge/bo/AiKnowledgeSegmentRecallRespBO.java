package cn.iocoder.yudao.module.ai.service.knowledge.bo;

import lombok.Data;

import java.util.List;

/**
 * 知识库检索结果（带三态裁决）
 */
@Data
public class AiKnowledgeSegmentRecallRespBO {

    /**
     * 命中段落，按相关度排序；为空时 incomplete 恒为 false（“有失败且无结果”已按 ERROR 抛出）
     */
    private List<AiKnowledgeSegmentSearchRespBO> segments;

    /**
     * 结果是否不完整：部分候选路发生基础设施故障但仍有结果。
     * 权限/版本排除、正常无命中不置位。
     */
    private boolean incomplete;

    public static AiKnowledgeSegmentRecallRespBO empty() {
        AiKnowledgeSegmentRecallRespBO result = new AiKnowledgeSegmentRecallRespBO();
        result.setSegments(List.of());
        result.setIncomplete(false);
        return result;
    }
}
