package cn.iocoder.yudao.module.ai.framework.web.core.handler;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyCode;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterConfigException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterInvariantException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeInvariantCode;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRetrievalUnavailableException;
import cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.segment.KnowledgeRetrievalErrorRespVO;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.InfraCause;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalInfraCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.*;

/**
 * HTTP 状态契约：infra→503、不变量→500、否定外溢→403；响应体只带稳定码与固定文案，零副作用。
 */
class KnowledgeRetrievalExceptionHandlerTest {

    private final KnowledgeRetrievalExceptionHandler handler = new KnowledgeRetrievalExceptionHandler();

    @Test
    @DisplayName("infra 家族全部映射 503，业务码与码表一致，消息不含上游细节")
    void infraMapsTo503() {
        for (RetrievalInfraCode infraCode : RetrievalInfraCode.values()) {
            ResponseEntity<CommonResult<?>> response = handler.handleUnavailable(
                    new KnowledgeRetrievalUnavailableException(infraCode, "upstream detail tenant=100 host=1.2.3.4"));
            assertEquals(503, response.getStatusCode().value(), "infra 码必须 503：" + infraCode);
            assertNotNull(response.getBody());
            assertEquals(infraCode.getErrorCode().getCode(), response.getBody().getCode());
            assertEquals(infraCode.getErrorCode().getMsg(), response.getBody().getMsg());
            assertFalse(response.getBody().getMsg().contains("tenant"), "不得回显租户");
            assertFalse(response.getBody().getMsg().contains("1.2.3.4"), "不得回显上游地址");
        }
    }

    @Test
    @DisplayName("ERROR 响应带 partial_failure + Cache-Control: no-store（不可缓存、不可转空列表）")
    void infraResponseCarriesPartialFailureAndNoStore() {
        ResponseEntity<CommonResult<?>> response = handler.handleUnavailable(
                new KnowledgeRetrievalUnavailableException(RetrievalInfraCode.ENGINE_RATE_LIMITED, "summary",
                        1, 1, InfraCause.RATE_LIMITED, true));

        assertEquals(503, response.getStatusCode().value());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals("no-cache", response.getHeaders().getFirst("Pragma"));

        Object data = response.getBody().getData();
        assertTrue(data instanceof KnowledgeRetrievalErrorRespVO.PartialFailure, "data 必须是 partial_failure");
        KnowledgeRetrievalErrorRespVO.PartialFailure partial =
                (KnowledgeRetrievalErrorRespVO.PartialFailure) data;
        assertEquals(1, partial.getFailedSources());
        assertEquals(1, partial.getEmptySucceededSources());
        assertEquals(InfraCause.RATE_LIMITED, partial.getCause());
        assertTrue(partial.getRetryable());
    }

    @Test
    @DisplayName("UNKNOWN 原因：partial_failure.retryable=false")
    void unknownCauseRetryableFalse() {
        ResponseEntity<CommonResult<?>> response = handler.handleUnavailable(
                new KnowledgeRetrievalUnavailableException(RetrievalInfraCode.INFRA_UNAVAILABLE, "wrapped",
                        1, 0, InfraCause.UNKNOWN, false));
        KnowledgeRetrievalErrorRespVO.PartialFailure partial =
                (KnowledgeRetrievalErrorRespVO.PartialFailure) response.getBody().getData();
        assertFalse(partial.getRetryable());
        assertEquals(InfraCause.UNKNOWN, partial.getCause());
    }

    @Test
    @DisplayName("不变量 → 500，DATA_INCONSISTENT / CONFIG_INVALID 各自独立码")
    void invariantMapsTo500() {
        ResponseEntity<CommonResult<?>> data = handler.handleInvariant(
                new KnowledgeFilterInvariantException(KnowledgeInvariantCode.DATA_INCONSISTENT, "rows=2"));
        assertEquals(500, data.getStatusCode().value());
        assertEquals(1_040_004_011, data.getBody().getCode());

        ResponseEntity<CommonResult<?>> config = handler.handleInvariant(new KnowledgeFilterConfigException("mode=x"));
        assertEquals(500, config.getStatusCode().value());
        assertEquals(1_040_004_012, config.getBody().getCode());
    }

    @Test
    @DisplayName("否定外溢 → 403 通用码，不回显 reason（不泄露库是否存在）")
    void deniedMapsTo403WithoutReason() {
        for (KnowledgeDenyCode denyCode : KnowledgeDenyCode.values()) {
            ResponseEntity<CommonResult<?>> response = handler.handleDenied(
                    new KnowledgeFilterDeniedException(denyCode, "内部原因 knowledgeId=14"));
            assertEquals(403, response.getStatusCode().value());
            assertEquals(403, response.getBody().getCode());
            assertEquals("没有该操作权限", response.getBody().getMsg());
            assertFalse(response.getBody().getMsg().contains(denyCode.code()));
            assertFalse(response.getBody().getMsg().contains("14"));
        }
    }

    @Test
    @DisplayName("内部不变量码不出现在响应体，也不出现在处理器日志里（对外只暴露 KB_DATA_INCONSISTENT）")
    void invariantCodeNeverLeaks() {
        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(KnowledgeRetrievalExceptionHandler.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            ResponseEntity<CommonResult<?>> response = handler.handleInvariant(
                    new KnowledgeFilterInvariantException(KnowledgeInvariantCode.CONCURRENT_MODIFICATION,
                            "权限变更版本冲突（并发修改），请重读后重试 knowledgeId=14"));

            String body = String.valueOf(response.getBody().getMsg()) + response.getBody().getCode();
            assertFalse(body.contains("CONCURRENT_MODIFICATION"), "响应体不得出现内部码");
            assertEquals(1_040_004_011, response.getBody().getCode(), "对外统一 KB_DATA_INCONSISTENT");

            String logs = appender.list.stream()
                    .map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                    .collect(java.util.stream.Collectors.joining("|"));
            assertFalse(logs.contains("CONCURRENT_MODIFICATION"), "日志不得出现内部码：" + logs);

            KnowledgeFilterInvariantException ex = new KnowledgeFilterInvariantException(
                    KnowledgeInvariantCode.CONCURRENT_MODIFICATION, "并发修改");
            assertFalse(ex.toString().contains("CONCURRENT_MODIFICATION"), "异常序列化不得含内部码");
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    @DisplayName("处理器只读异常、不写库：整个类无 JdbcTemplate/DAO 字段（反射断言）")
    void handlerHasNoWriteDependency() {
        for (java.lang.reflect.Field field : KnowledgeRetrievalExceptionHandler.class.getDeclaredFields()) {
            assertFalse(field.getType().getName().contains("JdbcTemplate"), "处理器不得注入 DB");
            assertFalse(field.getType().getName().contains("Mapper"), "处理器不得注入 Mapper");
        }
    }
}