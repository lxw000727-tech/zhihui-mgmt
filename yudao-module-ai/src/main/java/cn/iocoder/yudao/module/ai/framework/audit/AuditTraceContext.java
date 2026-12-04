package cn.iocoder.yudao.module.ai.framework.audit;

import cn.iocoder.yudao.framework.common.util.monitor.TracerUtils;
import org.slf4j.MDC;

import java.util.concurrent.Callable;

/**
 * 审计链路上下文：解析当前 trace，并支持显式透传到工作线程后清理，防止串号。
 *
 * <p>解析优先级：MDC {@code traceId}（Web 层/网关写入）→ OpenTelemetry {@link TracerUtils#getTraceId()}。
 * 都取不到时返回 {@code null}，由调用方写空串（{@code system_operate_log.trace_id} 为 NOT NULL DEFAULT ''）。
 * **绝不生成假值**。
 */
public final class AuditTraceContext {

    static final String MDC_TRACE_KEY = "traceId";

    private AuditTraceContext() {
    }

    /** 当前线程的 trace；无则 null */
    public static String current() {
        String fromMdc = MDC.get(MDC_TRACE_KEY);
        if (fromMdc != null && !fromMdc.isBlank()) {
            return fromMdc;
        }
        String fromOtel = TracerUtils.getTraceId();
        return fromOtel == null || fromOtel.isBlank() ? null : fromOtel;
    }

    /** 显式把 trace 放到当前线程（供已有 trace 的异步任务使用） */
    public static void set(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            MDC.remove(MDC_TRACE_KEY);
        } else {
            MDC.put(MDC_TRACE_KEY, traceId);
        }
    }

    /**
     * 在工作线程中带 trace 执行，结束后恢复调用前的值（不残留、不串号）。
     */
    public static <T> T propagate(String traceId, Callable<T> action) throws Exception {
        String previous = MDC.get(MDC_TRACE_KEY);
        set(traceId);
        try {
            return action.call();
        } finally {
            set(previous);
        }
    }
}