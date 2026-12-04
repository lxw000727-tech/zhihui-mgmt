package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.common.exception.ErrorCode;
import cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants;
import lombok.Getter;

/**
 * infra 码命名空间（ERROR(infra_code)）：检索基础设施故障，对外统一 HTTP 503 + 稳定业务码。
 *
 * 与否定码（{@link cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyCode}）、
 * 不变量码互不复用。声明顺序即多类故障同时发生时的对外暴露优先级（不可重试在前）。
 * 矩阵文档由这里的元数据生成，禁止只改文档不改码表。
 */
@Getter
public enum RetrievalInfraCode {

    /** 下游服务鉴权失败——是 infra，不是调用方无权限 */
    ENGINE_AUTH_FAILED(ErrorCodeConstants.KB_ENGINE_AUTH_FAILED, false, "ERROR", InfraCause.AUTH_FAILED,
            "下游引擎鉴权失败：HTTP 401/403、gRPC UNAUTHENTICATED 或 PERMISSION_DENIED、Milvus PermissionDenied"),

    ENGINE_BAD_RESPONSE(ErrorCodeConstants.KB_ENGINE_BAD_RESPONSE, false, "ERROR", InfraCause.BAD_RESPONSE,
            "响应不可用：JSON 解析/映射失败、其它 4xx、gRPC INVALID_ARGUMENT 类、Milvus Illegal* 类、结果节点结构不合法"),

    ENGINE_EMPTY_RESPONSE(ErrorCodeConstants.KB_ENGINE_EMPTY_RESPONSE, false, "ERROR", InfraCause.EMPTY_RESPONSE,
            "HTTP 200 但响应体缺少结果节点，或引擎返回 null（结果节点存在但为空数组属正常空，不在此列）"),

    RETRIEVAL_OVERLOADED(ErrorCodeConstants.KB_RETRIEVAL_OVERLOADED, true, "WARN", InfraCause.OVERLOADED,
            "检索线程池已满，任务被拒绝（AbortPolicy，不排队）"),

    ENGINE_RATE_LIMITED(ErrorCodeConstants.KB_ENGINE_RATE_LIMITED, true, "WARN", InfraCause.RATE_LIMITED,
            "下游限流：HTTP 429、gRPC RESOURCE_EXHAUSTED、Milvus RateLimit"),

    RETRIEVAL_TIMEOUT(ErrorCodeConstants.KB_RETRIEVAL_TIMEOUT, true, "WARN", InfraCause.TIMEOUT,
            "引擎调用抛出超时类型异常（InterruptedIOException/HttpTimeoutException/TimeoutException/"
                    + "QueryTimeoutException/SQLTimeoutException），或 HTTP 408/504、gRPC DEADLINE_EXCEEDED，"
                    + "或检索预算（单库预算 / 总 deadline）耗尽"),

    INFRA_UNAVAILABLE(ErrorCodeConstants.KB_INFRA_UNAVAILABLE, true, "ERROR", InfraCause.CONNECTION,
            "连接失败/断连/IO 错误、HTTP 5xx、gRPC UNAVAILABLE 类、DB 资源失败、Redis 连接失败、其它未细分的引擎故障");

    /** 对外 HTTP 状态：infra 家族统一 503 */
    public static final int HTTP_STATUS = 503;

    /** 审计动作：infra 不写操作日志；框架按 CommonResult.code≠0 记 api-access-log；召回计数不增 */
    public static final String AUDIT_ACTION = "api-access-log（框架自动，code≠0）；不写操作日志；召回计数不增；零业务写入";

    private final ErrorCode errorCode;
    private final boolean retryable;
    private final String logLevel;
    private final InfraCause defaultCause;
    private final String trigger;

    RetrievalInfraCode(ErrorCode errorCode, boolean retryable, String logLevel, InfraCause defaultCause,
                       String trigger) {
        this.errorCode = errorCode;
        this.retryable = retryable;
        this.logLevel = logLevel;
        this.defaultCause = defaultCause;
        this.trigger = trigger;
    }

    /** 未细分时的默认原因；分类器可覆盖（如封装丢类型 → UNKNOWN） */
    public InfraCause getDefaultCause() {
        return defaultCause;
    }

    /** 消息键：项目无 i18n 字典，以业务码常量名为键 */
    public String messageKey() {
        return "ErrorCodeConstants." + name();
    }
}
