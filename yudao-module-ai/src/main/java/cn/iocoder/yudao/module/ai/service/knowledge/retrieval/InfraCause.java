package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

/**
 * infra 故障的**原因维度**（与 infra 码正交）：同一个码可能由不同原因触发，指标按 cause 单列。
 *
 * <p>关键约定（ISSUE-110）：经 Spring AI 封装、无法从异常类型判定原因的故障一律记为
 * {@link #UNKNOWN}，**不承诺自动重试**（至多有限退避），指标单列，任务 4 原生读路径细分后回填。
 */
public enum InfraCause {

    /** 超时：类型化超时异常 / 408、504 / DEADLINE_EXCEEDED / 预算耗尽 */
    TIMEOUT(true),
    /** 限流：429 / RESOURCE_EXHAUSTED / Milvus RateLimit */
    RATE_LIMITED(true),
    /** 下游鉴权失败（infra，不是调用方无权限） */
    AUTH_FAILED(false),
    /** HTTP 2xx 缺结果节点 / 引擎返回 null */
    EMPTY_RESPONSE(false),
    /** 解析失败 / 其它 4xx / 请求类 gRPC 码 / Milvus Illegal* / 结果结构不合法 */
    BAD_RESPONSE(false),
    /** 连接失败、断连 */
    CONNECTION(true),
    /** 对端 5xx（504 归 TIMEOUT） */
    SERVER_ERROR(true),
    /** 其它 IO / 资源失败 */
    IO(true),
    /** 本服务线程池拒绝 */
    OVERLOADED(true),
    /**
     * 无法判定原因：SDK 封装丢类型、异常链无信号。不可承诺自动重试，仅允许有限退避；
     * 指标单列 unknown，供 ISSUE-110 收口对账。
     */
    UNKNOWN(false);

    private final boolean retryable;

    InfraCause(boolean retryable) {
        this.retryable = retryable;
    }

    public boolean isRetryable() {
        return retryable;
    }

    /** 指标标签值（小写下划线，避免高基数） */
    public String metricTag() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}