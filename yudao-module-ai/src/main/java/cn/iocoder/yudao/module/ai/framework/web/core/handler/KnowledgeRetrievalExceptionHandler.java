package cn.iocoder.yudao.module.ai.framework.web.core.handler;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterConfigException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterInvariantException;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRetrievalUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 知识库检索三态的 HTTP 映射（只作用于 AI 模块的 Controller）。
 *
 * <p>响应体统一用 {@link CommonResult}（code = 稳定业务码）；HTTP 状态：
 * <ul>
 * <li>ERROR(infra) → 503 + {@link KnowledgeRetrievalUnavailableException#getErrorCode()}</li>
 * <li>不变量 → 500 + KB_DATA_INCONSISTENT / KB_CONFIG_INVALID</li>
 * <li>业务否定 → 403 + 通用 FORBIDDEN（不回显 reason 码，避免泄露库是否存在）</li>
 * </ul>
 * 消息一律取错误码自带文案，绝不回显上游异常、租户号或引擎细节。
 */
@Slf4j
@RestControllerAdvice(basePackages = "cn.iocoder.yudao.module.ai.controller")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class KnowledgeRetrievalExceptionHandler {

    @ExceptionHandler(KnowledgeRetrievalUnavailableException.class)
    public ResponseEntity<CommonResult<?>> handleUnavailable(KnowledgeRetrievalUnavailableException ex) {
        // 上游细节只进日志
        log.error("[knowledge-retrieval][ERROR] code={} summary={}", ex.getInfraCode(), ex.getSummary());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(CommonResult.error(ex.getErrorCode().getCode(), ex.getErrorCode().getMsg()));
    }

    @ExceptionHandler(KnowledgeFilterInvariantException.class)
    public ResponseEntity<CommonResult<?>> handleInvariant(KnowledgeFilterInvariantException ex) {
        log.error("[knowledge-permission][INVARIANT] code={} msg={}", ex.getInvariantCode(), ex.getMessage());
        cn.iocoder.yudao.framework.common.exception.ErrorCode errorCode =
                ex instanceof KnowledgeFilterConfigException
                        ? ErrorCodeConstants.KB_CONFIG_INVALID : ErrorCodeConstants.KB_DATA_INCONSISTENT;
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(CommonResult.error(errorCode.getCode(), errorCode.getMsg()));
    }

    @ExceptionHandler(KnowledgeFilterDeniedException.class)
    public ResponseEntity<CommonResult<?>> handleDenied(KnowledgeFilterDeniedException ex) {
        // 否定码只进日志；对外统一“无权限”，不区分库不存在/未绑定/部门不符
        log.warn("[knowledge-permission][DENY] reason={} msg={}", ex.getReasonCode(), ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(CommonResult.error(
                cn.iocoder.yudao.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN));
    }
}