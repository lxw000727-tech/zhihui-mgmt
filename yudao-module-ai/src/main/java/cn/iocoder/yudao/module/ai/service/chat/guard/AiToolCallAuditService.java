package cn.iocoder.yudao.module.ai.service.chat.guard;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 护栏一审计：工具调用超限事件落库。
 *
 * 表 `ai_tool_call_audit`，显式写入 tenant_id（JdbcTemplate 不走租户拦截器）。
 */
@Slf4j
@Service
public class AiToolCallAuditService {

    @Resource
    private JdbcTemplate jdbcTemplate;

    public void recordLimit(Long tenantId, String traceId, Long userId, Long conversationId,
                            String toolName, int roundNo, int maxRounds) {
        try {
            jdbcTemplate.update("INSERT INTO ai_tool_call_audit " +
                            "(tenant_id, trace_id, user_id, conversation_id, question_id, tool_name, round_no, max_rounds, create_time) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    tenantId, traceId, userId, conversationId, traceId, toolName, roundNo, maxRounds,
                    LocalDateTime.now());
        } catch (Exception ex) {
            log.error("[recordLimit][工具超限审计写入失败] trace({}) user({}) tool({}) round({})",
                    traceId, userId, toolName, roundNo, ex);
        }
    }
}