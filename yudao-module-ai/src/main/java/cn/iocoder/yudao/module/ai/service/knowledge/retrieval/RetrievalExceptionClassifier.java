package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.milvus.exception.MilvusException;
import io.milvus.grpc.ErrorCode;
import org.elasticsearch.client.ResponseException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.http.HttpTimeoutException;
import java.sql.SQLTimeoutException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;

/**
 * 检索故障分类器：把引擎调用抛出的异常映射到 {@link RetrievalInfraCode}。
 *
 * 只按异常类型 / HTTP 状态 / gRPC Code / Milvus 状态枚举分类，不读 message 字符串。
 * 返回 null 表示“无法判定”——调用方按未知异常上抛，走框架稳定 INTERNAL（HTTP 500），
 * 不得默认落任何否定码或 ACCESS_DENIED。
 *
 * 互斥性：自外向内遍历 cause 链，首个可判定的异常决定类别；各类别的触发集合两两不相交
 * （超时类型 ∪ 408/504 ∪ DEADLINE_EXCEEDED；429 ∪ RESOURCE_EXHAUSTED；401/403 ∪ UNAUTHENTICATED/PERMISSION_DENIED；
 * JSON 类型 ∪ 其它 4xx ∪ 请求类 gRPC/Milvus 码；连接与 IO 类型 ∪ 5xx；线程池拒绝）。
 *
 * 注意区分：调用方未认证/无权限由 Spring Security 在进入服务前处理（401/403，不是 infra）；
 * 这里判定的 401/403 一律是**下游引擎**的鉴权失败，属 infra。
 */
public final class RetrievalExceptionClassifier {

    private static final int MAX_DEPTH = 16;
    /** 旧版本 Spring 的 WebClient 响应异常未继承 RestClientResponseException，按类型名识别后调 getStatusCode() */
    private static final String WEB_CLIENT_RESPONSE_EXCEPTION =
            "org.springframework.web.reactive.function.client.WebClientResponseException";

    private RetrievalExceptionClassifier() {
    }

    public static RetrievalInfraCode classify(Throwable ex) {
        Throwable cur = ex;
        for (int depth = 0; cur != null && depth < MAX_DEPTH; depth++, cur = cur.getCause()) {
            RetrievalInfraCode code = classifySingle(cur);
            if (code != null) {
                return code;
            }
        }
        return null;
    }

    private static RetrievalInfraCode classifySingle(Throwable cur) {
        // 1) 适配器已判定类别
        if (cur instanceof RetrievalEngineException engine) {
            return engine.getInfraCode();
        }
        // 2) 自身线程池拒绝（含 Spring TaskRejectedException）
        if (cur instanceof RejectedExecutionException) {
            return RetrievalInfraCode.RETRIEVAL_OVERLOADED;
        }
        // 3) 超时类型（HttpTimeoutException 也可能是连接超时，同属超时）
        if (cur instanceof InterruptedIOException || cur instanceof HttpTimeoutException
                || cur instanceof TimeoutException || cur instanceof QueryTimeoutException
                || cur instanceof SQLTimeoutException) {
            return RetrievalInfraCode.RETRIEVAL_TIMEOUT;
        }
        // 4) 响应不可解析
        if (cur instanceof JsonProcessingException) {
            return RetrievalInfraCode.ENGINE_BAD_RESPONSE;
        }
        // 5) HTTP 状态码（ES RestClient / Spring RestClient / WebClient）
        Integer httpStatus = httpStatus(cur);
        if (httpStatus != null) {
            return byHttpStatus(httpStatus);
        }
        // 6) gRPC 状态码
        if (cur instanceof StatusRuntimeException grpc) {
            return byGrpcCode(grpc.getStatus().getCode());
        }
        // 7) Milvus 服务端状态枚举（原生 SDK 路径才有；见矩阵“已知边界”）
        if (cur instanceof MilvusException milvus) {
            return byMilvusStatus(milvus.getStatus());
        }
        // 8) 连接/IO/资源失败
        if (cur instanceof DataAccessResourceFailureException || cur instanceof IOException) {
            return RetrievalInfraCode.INFRA_UNAVAILABLE;
        }
        if (classNameStartsWith(cur, "org.springframework.data.redis.RedisConnectionFailure")
                || classNameStartsWith(cur, "co.elastic.clients.transport")
                || classNameStartsWith(cur, "io.milvus.exception")) {
            return RetrievalInfraCode.INFRA_UNAVAILABLE;
        }
        return null;
    }

    static Integer httpStatus(Throwable cur) {
        if (cur instanceof RestClientResponseException rest) {
            return rest.getStatusCode().value();
        }
        if (cur instanceof ResponseException es) {
            return es.getResponse().getStatusLine().getStatusCode();
        }
        if (WEB_CLIENT_RESPONSE_EXCEPTION.equals(cur.getClass().getName())) {
            try {
                Object status = cur.getClass().getMethod("getStatusCode").invoke(cur);
                return status instanceof HttpStatusCode http ? http.value() : null;
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }
        return null;
    }

    static RetrievalInfraCode byHttpStatus(int status) {
        if (status >= 500) {
            return status == 504 ? RetrievalInfraCode.RETRIEVAL_TIMEOUT : RetrievalInfraCode.INFRA_UNAVAILABLE;
        }
        return switch (status) {
            case 401, 403 -> RetrievalInfraCode.ENGINE_AUTH_FAILED;
            case 408 -> RetrievalInfraCode.RETRIEVAL_TIMEOUT;
            case 429 -> RetrievalInfraCode.ENGINE_RATE_LIMITED;
            default -> RetrievalInfraCode.ENGINE_BAD_RESPONSE;
        };
    }

    static RetrievalInfraCode byGrpcCode(Status.Code code) {
        return switch (code) {
            case DEADLINE_EXCEEDED -> RetrievalInfraCode.RETRIEVAL_TIMEOUT;
            case RESOURCE_EXHAUSTED -> RetrievalInfraCode.ENGINE_RATE_LIMITED;
            case UNAUTHENTICATED, PERMISSION_DENIED -> RetrievalInfraCode.ENGINE_AUTH_FAILED;
            case INVALID_ARGUMENT, NOT_FOUND, ALREADY_EXISTS, FAILED_PRECONDITION, OUT_OF_RANGE, UNIMPLEMENTED ->
                    RetrievalInfraCode.ENGINE_BAD_RESPONSE;
            default -> RetrievalInfraCode.INFRA_UNAVAILABLE;
        };
    }

    static RetrievalInfraCode byMilvusStatus(Integer status) {
        ErrorCode code = status == null ? null : ErrorCode.forNumber(status);
        if (code == null) {
            return RetrievalInfraCode.INFRA_UNAVAILABLE;
        }
        return switch (code) {
            case PermissionDenied -> RetrievalInfraCode.ENGINE_AUTH_FAILED;
            case RateLimit -> RetrievalInfraCode.ENGINE_RATE_LIMITED;
            case IllegalArgument, IllegalDimension, IllegalIndexType, IllegalCollectionName, IllegalTOPK,
                 IllegalRowRecord, IllegalVectorID, IllegalSearchResult, IllegalNLIST, IllegalMetricType ->
                    RetrievalInfraCode.ENGINE_BAD_RESPONSE;
            default -> RetrievalInfraCode.INFRA_UNAVAILABLE;
        };
    }

    private static boolean classNameStartsWith(Throwable cur, String prefix) {
        return cur.getClass().getName().startsWith(prefix);
    }
}
