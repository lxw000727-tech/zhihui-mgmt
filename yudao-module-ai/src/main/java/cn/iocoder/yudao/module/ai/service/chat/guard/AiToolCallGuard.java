package cn.iocoder.yudao.module.ai.service.chat.guard;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 护栏一：工具调用轮数上限。
 *
 * 轮数按“工具回调次数”计（同一轮模型并行调用多个工具时，每个工具各计 1 次），默认上限 5；
 * 超过上限后不再执行真实工具，返回明确的 TOOL_CALL_LIMIT 结果给模型，并落一条审计。
 */
@Slf4j
@Service
public class AiToolCallGuard {

    private static final String LIMIT_MESSAGE =
            "工具调用已达上限，请立即基于已有工具结果作答；如已有结果不足以回答，请明确告知用户「工具调用已达上限」。";

    private static final ThreadLocal<RequestContext> CURRENT = new ThreadLocal<>();

    @Resource
    private AiGuardrailProperties properties;
    @Resource
    private AiToolCallAuditService auditService;
    @Resource
    private AiToolResultTruncator truncator;
    public RequestContext begin(Long tenantId, String traceId, Long userId, Long conversationId) {
        RequestContext context = new RequestContext(tenantId, traceId, userId, conversationId);
        CURRENT.set(context);
        return context;
    }

    public void end() {
        CURRENT.remove();
    }

    public RequestContext current() {
        return CURRENT.get();
    }

    /**
     * 用当前请求上下文包装工具回调；无上下文时原样返回（如标题生成等非问答调用）。
     */
    public List<ToolCallback> wrapAll(List<ToolCallback> callbacks) {
        RequestContext context = CURRENT.get();
        if (context == null || callbacks == null || callbacks.isEmpty()) {
            return callbacks;
        }
        List<ToolCallback> wrapped = new ArrayList<>(callbacks.size());
        for (ToolCallback callback : callbacks) {
            wrapped.add(new GuardedToolCallback(callback, context));
        }
        return wrapped;
    }

    public boolean wasLimitHit(RequestContext context) {
        return context != null && context.limitHit.get();
    }

    private final class GuardedToolCallback implements ToolCallback {

        private final ToolCallback delegate;
        private final RequestContext context;

        private GuardedToolCallback(ToolCallback delegate, RequestContext context) {
            this.delegate = delegate;
            this.context = context;
        }

        @Override
        public ToolDefinition getToolDefinition() {
            return delegate.getToolDefinition();
        }

        @Override
        public ToolMetadata getToolMetadata() {
            return delegate.getToolMetadata();
        }

        @Override
        public String call(String toolInput) {
            return call(toolInput, null);
        }

        @Override
        public String call(String toolInput, ToolContext toolContext) {
            int round = context.rounds.incrementAndGet();
            String toolName = safeToolName();
            if (round > properties.getMaxToolRounds()) {
                context.limitHit.set(true);
                if (context.limitAudited.compareAndSet(false, true)) {
                    auditService.recordLimit(context.tenantId, context.traceId, context.userId,
                            context.conversationId, toolName, round, properties.getMaxToolRounds());
                    log.warn("[tool-call-limit][trace({}) user({}) conversation({}) tool({}) round({}) max({})]",
                            context.traceId, context.userId, context.conversationId, toolName, round,
                            properties.getMaxToolRounds());
                }
                return "{\"error\":\"TOOL_CALL_LIMIT\",\"round\":" + round
                        + ",\"maxRounds\":" + properties.getMaxToolRounds()
                        + ",\"message\":\"" + LIMIT_MESSAGE + "\"}";
            }
            String result = toolContext != null ? delegate.call(toolInput, toolContext) : delegate.call(toolInput);
            return truncator != null ? truncator.truncate(result) : result;
        }

        private String safeToolName() {
            try {
                return delegate.getToolDefinition() != null ? delegate.getToolDefinition().name() : "unknown";
            } catch (Exception ex) {
                return "unknown";
            }
        }
    }

    /** 一次问答的工具调用上下文 */
    public static final class RequestContext {
        private final Long tenantId;
        private final String traceId;
        private final Long userId;
        private final Long conversationId;
        private final AtomicInteger rounds = new AtomicInteger();
        private final AtomicBoolean limitHit = new AtomicBoolean();
        private final AtomicBoolean limitAudited = new AtomicBoolean();

        private RequestContext(Long tenantId, String traceId, Long userId, Long conversationId) {
            this.tenantId = tenantId;
            this.traceId = traceId;
            this.userId = userId;
            this.conversationId = conversationId;
        }
    }
}