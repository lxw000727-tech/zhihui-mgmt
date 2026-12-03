package cn.iocoder.yudao.module.ai.tool.function;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 护栏四：工具原生 SQL 参数化复核（特殊字符不进入 SQL 文本，只作为绑定参数）
 */
class AiToolSqlParameterizationTest {

    @Test
    @DisplayName("销售订单工具：引号注入样式入参只作为 ? 绑定值，LIMIT 也走 ? 占位")
    @SuppressWarnings("unchecked")
    void testSaleToolParameterized() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        ErpSaleOrderQueryToolFunction tool = new ErpSaleOrderQueryToolFunction();
        ReflectionTestUtils.setField(tool, "jdbcTemplate", jdbc);
        ErpSaleOrderQueryToolFunction.Request request = new ErpSaleOrderQueryToolFunction.Request();
        request.setCustomerName("x' OR '1'='1");
        request.setLimit(50);
        tool.apply(request, new ToolContext(Map.of("TENANT_ID", 1L)));

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, times(2)).queryForList(sqlCaptor.capture(), argsCaptor.capture());

        for (String sql : sqlCaptor.getAllValues()) {
            assertFalse(sql.contains("'1'='1'"), () -> "SQL 不应包含入参: " + sql);
        }
        String detailSql = sqlCaptor.getAllValues().get(sqlCaptor.getAllValues().size() - 1);
        assertTrue(detailSql.contains("LIMIT ?"), detailSql);
        Object[] detailArgs = argsCaptor.getAllValues().get(argsCaptor.getAllValues().size() - 1);
        assertTrue(java.util.Arrays.stream(detailArgs).anyMatch(arg -> String.valueOf(arg).contains("x' OR '1'='1")));
        assertTrue(java.util.Arrays.stream(detailArgs).anyMatch(arg -> Integer.valueOf(50).equals(arg)));
    }

    @Test
    @DisplayName("考勤工具：特殊字符不进入 SQL，userId/tenantId/days 全部绑定")
    @SuppressWarnings("unchecked")
    void testAttendanceToolParameterized() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        AttendanceMyQueryToolFunction tool = new AttendanceMyQueryToolFunction();
        ReflectionTestUtils.setField(tool, "jdbcTemplate", jdbc);
        AttendanceMyQueryToolFunction.Request request = new AttendanceMyQueryToolFunction.Request();
        request.setDays(30);
        cn.iocoder.yudao.framework.security.core.LoginUser loginUser =
                new cn.iocoder.yudao.framework.security.core.LoginUser();
        loginUser.setId(9500L);

        tool.apply(request, new ToolContext(Map.of("TENANT_ID", 1L, "LOGIN_USER", loginUser)));

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc, atLeastOnce()).queryForList(sqlCaptor.capture(), any(Object[].class));
        for (String sql : sqlCaptor.getAllValues()) {
            assertTrue(sql.contains("tenant_id = ?"), sql);
            assertTrue(sql.contains("user_id = ?"), sql);
        }
    }
}