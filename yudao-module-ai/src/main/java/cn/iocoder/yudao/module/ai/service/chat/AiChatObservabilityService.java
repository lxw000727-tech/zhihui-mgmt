package cn.iocoder.yudao.module.ai.service.chat;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * AI 问答可观测落数（五步耗时/token/拒答）。
 * 审计表 L170 口径：租户必须取当前上下文，禁止写死。
 */
@Slf4j
@Service
public class AiChatObservabilityService {

    @Resource
    private JdbcTemplate jdbcTemplate;

    public void record(String traceId, Long userId, Long conversationId, String domain,
                       String sensitiveResult, int inputTokens, int outputTokens,
                       long intentMs, long sensitiveMs, long retrieveMs, long generateMs, long auditMs,
                       boolean refused, String refusalReason) {
        try {
            Long tenantId = TenantContextHolder.getRequiredTenantId();
            jdbcTemplate.update("INSERT INTO ai_chat_observability("
                            + "tenant_id,trace_id,user_id,conversation_id,domain,sensitive_result,"
                            + "input_tokens,output_tokens,intent_ms,sensitive_ms,retrieve_ms,generate_ms,audit_ms,"
                            + "total_ms,refused,refusal_reason,creator,updater,deleted) "
                            + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?, 'system','system',0)",
                    tenantId, traceId, userId, conversationId, domain, sensitiveResult,
                    inputTokens, outputTokens, intentMs, sensitiveMs, retrieveMs, generateMs, auditMs,
                    intentMs + sensitiveMs + retrieveMs + generateMs + auditMs,
                    refused, refusalReason);
        } catch (Exception ex) {
            log.warn("[record][AI可观测落数失败 traceId({})]", traceId, ex);
        }
    }
}
