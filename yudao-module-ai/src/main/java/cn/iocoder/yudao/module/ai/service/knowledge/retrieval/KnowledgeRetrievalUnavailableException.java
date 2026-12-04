package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.common.exception.ErrorCode;
import lombok.Getter;

/**
 * 检索不可用（ERROR 态，infra 码）：全候选基础设施失败，或部分失败且无任何结果（无法证明“确实无匹配”，不伪装空结果）。
 *
 * <p>对外 HTTP 503 + {@link #getErrorCode()}，响应带 partial_failure 信息（失败源数、成功但为空的源数、
 * 原因维度、是否可重试）与 {@code Cache-Control: no-store}；消息固定文案，不含上游细节。
 * {@code summary} 只进日志。
 */
@Getter
public class KnowledgeRetrievalUnavailableException extends RuntimeException {

    private final RetrievalInfraCode infraCode;
    private final String summary;
    private final int failedSources;
    private final int emptySucceededSources;
    /** 与 Throwable.getCause 区分命名：这是原因维度，不是嵌套异常 */
    private final InfraCause infraCause;
    private final boolean retryable;

    public KnowledgeRetrievalUnavailableException(RetrievalInfraCode infraCode, String summary) {
        this(infraCode, summary, 1, 0, infraCode.getDefaultCause(), infraCode.isRetryable());
    }

    public KnowledgeRetrievalUnavailableException(RetrievalInfraCode infraCode, String summary, int failedSources,
                                                  int emptySucceededSources, InfraCause cause, boolean retryable) {
        super(infraCode.getErrorCode().getMsg());
        this.infraCode = infraCode;
        this.summary = summary;
        this.failedSources = failedSources;
        this.emptySucceededSources = emptySucceededSources;
        this.infraCause = cause == null ? InfraCause.UNKNOWN : cause;
        this.retryable = retryable;
    }

    public ErrorCode getErrorCode() {
        return infraCode.getErrorCode();
    }

    public int getEmptySucceededSources() {
        return emptySucceededSources;
    }
}