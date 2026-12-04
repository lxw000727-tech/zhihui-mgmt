package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.common.exception.ErrorCode;
import lombok.Getter;

/**
 * 检索不可用（ERROR 态，infra 码）：全候选基础设施失败，或部分失败且无任何结果（无法证明“确实无匹配”，不伪装空结果）。
 * 对外 HTTP 503 + {@link #getErrorCode()}；summary 只进日志，不得回显给调用方。
 */
@Getter
public class KnowledgeRetrievalUnavailableException extends RuntimeException {

    private final RetrievalInfraCode infraCode;
    private final String summary;

    public KnowledgeRetrievalUnavailableException(RetrievalInfraCode infraCode, String summary) {
        super(infraCode.getErrorCode().getMsg());
        this.infraCode = infraCode;
        this.summary = summary;
    }

    public ErrorCode getErrorCode() {
        return infraCode.getErrorCode();
    }
}
