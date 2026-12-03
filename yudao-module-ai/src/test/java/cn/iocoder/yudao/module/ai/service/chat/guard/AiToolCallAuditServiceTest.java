package cn.iocoder.yudao.module.ai.service.chat.guard;

import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 护栏一：工具超限审计真实落库（H2）
 */
class AiToolCallAuditServiceTest extends BaseDbUnitTest {

    @Resource
    private DataSource dataSource;

    private AiToolCallAuditService auditService;
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate = new JdbcTemplate(dataSource);
        auditService = new AiToolCallAuditService();
        ReflectionTestUtils.setField(auditService, "jdbcTemplate", jdbcTemplate);
    }

    @Test
    @DisplayName("超限审计：tenant/trace/user/conversation/tool/round/max 全字段落库")
    void testRecordLimit() {
        auditService.recordLimit(1L, "trace-abc", 9500L, 3L, "erp_sale_order_query", 6, 5);

        Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM ai_tool_call_audit WHERE trace_id = ?",
                "trace-abc");
        assertEquals(1L, ((Number) row.get("tenant_id")).longValue());
        assertEquals(9500L, ((Number) row.get("user_id")).longValue());
        assertEquals(3L, ((Number) row.get("conversation_id")).longValue());
        assertEquals("erp_sale_order_query", row.get("tool_name"));
        assertEquals(6, ((Number) row.get("round_no")).intValue());
        assertEquals(5, ((Number) row.get("max_rounds")).intValue());
        assertEquals("trace-abc", row.get("question_id"));
    }
}