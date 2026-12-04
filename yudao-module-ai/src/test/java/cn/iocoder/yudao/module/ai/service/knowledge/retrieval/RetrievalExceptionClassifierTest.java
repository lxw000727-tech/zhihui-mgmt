package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.grpc.Status;
import io.milvus.exception.MilvusException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLTimeoutException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 分类器契约：只按异常类型 / HTTP 状态 / gRPC Code / Milvus 状态枚举分类；各类触发集合互斥；
 * 无法判定返回 null（走 INTERNAL），不默认落否定码。
 */
class RetrievalExceptionClassifierTest {

    @Test
    @DisplayName("超时家族：各类型都归 RETRIEVAL_TIMEOUT，且不误入其它类别")
    void timeoutFamily() {
        assertCode(RetrievalInfraCode.RETRIEVAL_TIMEOUT,
                new SocketTimeoutException("read timed out"),
                new HttpTimeoutException("request timed out"),
                new TimeoutException("future timed out"),
                new QueryTimeoutException("sql slow"),
                new SQLTimeoutException("sql timeout"),
                new InterruptedIOException("interrupted"),
                httpException(408),
                httpException(504),
                Status.DEADLINE_EXCEEDED.asRuntimeException());
    }

    @Test
    @DisplayName("限流：HTTP 429 / gRPC RESOURCE_EXHAUSTED / Milvus RateLimit(49)")
    void rateLimitFamily() {
        assertCode(RetrievalInfraCode.ENGINE_RATE_LIMITED,
                httpException(429),
                Status.RESOURCE_EXHAUSTED.asRuntimeException(),
                new MilvusException("rate limit exceeded", 49));
    }

    @Test
    @DisplayName("下游鉴权失败是 infra：HTTP 401/403、gRPC UNAUTHENTICATED/PERMISSION_DENIED、Milvus PermissionDenied(3)")
    void downstreamAuthIsInfra() {
        assertCode(RetrievalInfraCode.ENGINE_AUTH_FAILED,
                httpException(401),
                httpException(403),
                Status.UNAUTHENTICATED.asRuntimeException(),
                Status.PERMISSION_DENIED.asRuntimeException(),
                new MilvusException("permission denied", 3));
        assertFalse(RetrievalInfraCode.ENGINE_AUTH_FAILED.isRetryable());
    }

    @Test
    @DisplayName("格式错：JSON 解析失败 / 其它 4xx / 请求类 gRPC 码 / Milvus Illegal* 类")
    void badResponseFamily() {
        assertCode(RetrievalInfraCode.ENGINE_BAD_RESPONSE,
                new JsonParseLikeException(),
                httpException(400),
                httpException(404),
                httpException(422),
                Status.INVALID_ARGUMENT.asRuntimeException(),
                new MilvusException("illegal topk", 10));
    }

    @Test
    @DisplayName("空响应：适配器显式判定（HTTP 2xx 缺结果节点 / 引擎返回 null）")
    void emptyResponseFamily() {
        assertCode(RetrievalInfraCode.ENGINE_EMPTY_RESPONSE,
                new RetrievalEngineException(RetrievalInfraCode.ENGINE_EMPTY_RESPONSE, "no hits node"));
        assertFalse(RetrievalInfraCode.ENGINE_EMPTY_RESPONSE.isRetryable());
    }

    @Test
    @DisplayName("不可用：连接/IO/资源失败、5xx（504 除外）、其它 gRPC 码")
    void unavailableFamily() {
        assertCode(RetrievalInfraCode.INFRA_UNAVAILABLE,
                new ConnectException("connection refused"),
                new IOException("broken pipe"),
                new DataAccessResourceFailureException("db down"),
                httpException(500),
                httpException(502),
                httpException(503),
                Status.UNAVAILABLE.asRuntimeException());
    }

    @Test
    @DisplayName("过载：本服务线程池拒绝")
    void overloadedFamily() {
        assertCode(RetrievalInfraCode.RETRIEVAL_OVERLOADED, new RejectedExecutionException("pool full"));
        assertTrue(RetrievalInfraCode.RETRIEVAL_OVERLOADED.isRetryable());
    }

    @Test
    @DisplayName("互斥性：408/504 只归超时、不归不可用；429 不归超时；401 不归不可用")
    void categoriesAreMutuallyExclusive() {
        assertNotEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, RetrievalExceptionClassifier.byHttpStatus(408));
        assertNotEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, RetrievalExceptionClassifier.byHttpStatus(504));
        assertNotEquals(RetrievalInfraCode.RETRIEVAL_TIMEOUT, RetrievalExceptionClassifier.byHttpStatus(429));
        assertNotEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, RetrievalExceptionClassifier.byHttpStatus(401));
        assertNotEquals(RetrievalInfraCode.RETRIEVAL_TIMEOUT, RetrievalExceptionClassifier.byGrpcCode(Status.Code.UNAVAILABLE));
        assertNotEquals(RetrievalInfraCode.ENGINE_BAD_RESPONSE, RetrievalExceptionClassifier.byGrpcCode(Status.Code.UNAUTHENTICATED));
    }

    @Test
    @DisplayName("cause 链：外层包装不影响分类（首层无法判定时向内找）")
    void causeChainIsFollowed() {
        assertEquals(RetrievalInfraCode.RETRIEVAL_TIMEOUT, RetrievalExceptionClassifier.classify(
                new RuntimeException("wrapper", new SocketTimeoutException("read timed out"))));
        assertEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, RetrievalExceptionClassifier.classify(
                new RuntimeException("wrapper", new IllegalStateException("x", new ConnectException("refused")))));
    }

    @Test
    @DisplayName("无法判定 → null（走 INTERNAL），不默认落任何否定/infra 码")
    void unknownReturnsNull() {
        assertNull(RetrievalExceptionClassifier.classify(new IllegalStateException("programming bug")));
        assertNull(RetrievalExceptionClassifier.classify(new IllegalArgumentException("bad input")));
        assertNull(RetrievalExceptionClassifier.classify(new NullPointerException("npe")));
    }

    @Test
    @DisplayName("不按 message 匹配：仅文本含“timeout/429”的普通异常不得被分类")
    void messageTextDoesNotDriveClassification() {
        assertNull(RetrievalExceptionClassifier.classify(new RuntimeException("timeout rate limit 429 401")));
        assertNull(RetrievalExceptionClassifier.classify(new IllegalStateException("Search failed! code 8")));
    }

    // ========== helper ==========

    private static void assertCode(RetrievalInfraCode expected, Throwable... samples) {
        Map<String, RetrievalInfraCode> actual = new LinkedHashMap<>();
        for (Throwable sample : samples) {
            actual.put(sample.getClass().getSimpleName() + ":" + sample.getMessage(),
                    RetrievalExceptionClassifier.classify(sample));
        }
        actual.forEach((sample, code) -> assertEquals(expected, code, "样本分类错误：" + sample));
    }

    private static RestClientResponseException httpException(int status) {
        return new RestClientResponseException("http " + status, status, "status " + status,
                HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8);
    }

    /** JsonProcessingException 是抽象类，用最小子类代表解析失败 */
    private static final class JsonParseLikeException extends JsonProcessingException {
        private JsonParseLikeException() {
            super("unexpected token");
        }
    }
}