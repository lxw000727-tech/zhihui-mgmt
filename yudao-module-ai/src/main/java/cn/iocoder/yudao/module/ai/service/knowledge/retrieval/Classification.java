package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

/**
 * 分类结果：infra 码 + 原因维度。
 *
 * @param code 对外稳定码
 * @param cause 原因（指标维度；UNKNOWN 表示封装丢类型，见 ISSUE-110）
 */
public record Classification(RetrievalInfraCode code, InfraCause cause) {

    public boolean retryable() {
        return code.isRetryable() && cause.isRetryable();
    }
}