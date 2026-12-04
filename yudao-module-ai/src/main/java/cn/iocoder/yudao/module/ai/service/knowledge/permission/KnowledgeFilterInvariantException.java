package cn.iocoder.yudao.module.ai.service.knowledge.permission;

/**
 * 不变量被破坏：数据/配置自相矛盾。HTTP 500 + 稳定业务码，不可重试，不属于否定码也不是 infra。
 */
public class KnowledgeFilterInvariantException extends RuntimeException {

    private final KnowledgeInvariantCode invariantCode;

    public KnowledgeFilterInvariantException(KnowledgeInvariantCode invariantCode, String message) {
        super(message);
        this.invariantCode = invariantCode;
    }

    public KnowledgeInvariantCode getInvariantCode() {
        return invariantCode;
    }
}
