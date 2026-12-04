package cn.iocoder.yudao.module.ai.framework.web.core.handler;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.segment.KnowledgeRetrievalErrorRespVO;
import cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterConfigException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterInvariantException;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRetrievalState;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRetrievalUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 知识库检索三态的 HTTP 映射（只作用于 AI 模块的 Controller）。
 *
 * <p>响应体统一用 {@link CommonResult}（code = 稳定业务码）；HTTP 状态：
 * <ul>
 * <li>ERROR(infra) → 503 + {@link KnowledgeRetrievalUnavailableException#getErrorCode()}，
 * 带 partial_failure（失败源数 / 成功但为空源数 / 原因 / 可重试）与 {@code Cache-Control: no-store}；</li>
 * <li>不变量 → 500 + KB_DATA_INCONSISTENT / KB_CONFIG_INVALID；</li>
 * <li>业务否定 → 403 + 通用 FORBIDDEN（不回显 reason，避免泄露库是否存在）。</li>
 * </ul>
 * 消息一律取错误码自带文案，绝不回显上游异常、租户号或引擎细节。
 */
@Slf4j
@RestControllerAdvice(basePackages = "cn.iocoder.yudao.module.ai.controller")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class KnowledgeRetrievalExceptionHandler {

    /** ERROR 响应禁止缓存：部分失败的结果不完整，缓存会把“缺一块”固化给所有调用方 */
    static final String NO_STORE = "no-store";

    @ExceptionHandler(KnowledgeRetrievalUnavailableException.class)
    public ResponseEntity<CommonResult<?>> handleUnavailable(KnowledgeRetrievalUnavailableException ex) {
        // 上游细节只进日志
        log.error("[knowledge-retrieval][ERROR] code={} cause={} failedSources={} emptySucceededSources={} summary={}",
                ex.getInfraCode(), ex.getInfraCause(), ex.getFailedSources(), ex.getEmptySucceededSources(),
                ex.getSummary());
        KnowledgeRetrievalErrorRespVO.PartialFailure partial = new KnowledgeRetrievalErrorRespVO.PartialFailure();
        partial.setFailedSources(ex.getFailedSources());
        partial.setEmptySucceededSources(ex.getEmptySucceededSources());
        partial.setCause(ex.getInfraCause());
        partial.setRetryable(ex.isRetryable());
        CommonResult<?> body = CommonResult.error(ex.getErrorCode().getCode(), ex.getErrorCode().getMsg())
                .setData(partial); // data 只承载 partial_failure 结构，不含命中文档
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .cacheControl(CacheControl.noStore())
                .header("Pragma", "no-cache")
                .body(body);
    }

    @ExceptionHandler(KnowledgeFilterInvariantException.class)
    public ResponseEntity<CommonResult<?>> handleInvariant(KnowledgeFilterInvariantException ex) {
        // 内部不变量码不写日志、不写响应：只输出对外码（运维可从固定文案区分冲突与数据损坏）
        log.error("[knowledge-permission][INVARIANT] msg={}", ex.getMessage());
        cn.iocoder.yudao.framework.common.exception.ErrorCode errorCode =
                ex instanceof KnowledgeFilterConfigException
                        ? ErrorCodeConstants.KB_CONFIG_INVALID : ErrorCodeConstants.KB_DATA_INCONSISTENT;
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .cacheControl(CacheControl.noStore())
                .body(CommonResult.error(errorCode.getCode(), errorCode.getMsg()));
    }

    @ExceptionHandler(KnowledgeFilterDeniedException.class)
    public ResponseEntity<CommonResult<?>> handleDenied(KnowledgeFilterDeniedException ex) {
        // 否定码只进日志（含 internal_reason，见 KnowledgePermissionService 的安全日志）；对外统一“无权限”
        log.warn("[knowledge-permission][DENY] reason={} internalReason={} msg={}",
                ex.getReasonCode(), ex.getInternalReason(), ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .cacheControl(CacheControl.noStore())
                .body(CommonResult.error(
                        cn.iocoder.yudao.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN));
    }

    /** 供测试断言：ERROR 响应必须是 DEPLOY 三态中的 ERROR */
    public static KnowledgeRetrievalState stateOf(KnowledgeRetrievalUnavailableException ex) {
        return KnowledgeRetrievalState.ERROR;
    }
}