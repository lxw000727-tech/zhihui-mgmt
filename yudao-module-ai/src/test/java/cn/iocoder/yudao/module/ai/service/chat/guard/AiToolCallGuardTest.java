package cn.iocoder.yudao.module.ai.service.chat.guard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 护栏一：工具调用轮数上限
 */
class AiToolCallGuardTest {

    private AiToolCallGuard guard;
    private AiToolCallAuditService auditService;

    @BeforeEach
    void setUp() {
        AiGuardrailProperties properties = new AiGuardrailProperties();
        ReflectionTestUtils.setField(properties, "maxToolRounds", 5);
        ReflectionTestUtils.setField(properties, "maxToolRows", 50);
        ReflectionTestUtils.setField(properties, "maxToolChars", 12000);
        ReflectionTestUtils.setField(properties, "dailyQuota", 200);
        auditService = mock(AiToolCallAuditService.class);
        guard = new AiToolCallGuard();
        ReflectionTestUtils.setField(guard, "properties", properties);
        ReflectionTestUtils.setField(guard, "auditService", auditService);
    }

    @Test
    @DisplayName("第 6 次工具调用被截停：前 5 次真实执行、返回 TOOL_CALL_LIMIT、审计仅一条")
    void testRoundLimit() {
        ToolCallback delegate = mock(ToolCallback.class);
        when(delegate.getToolDefinition()).thenReturn(DefaultToolDefinition.builder()
                .name("erp_sale_order_query").description("d").inputSchema("{}").build());
        when(delegate.call(anyString())).thenReturn("{\"total\":1}");

        AiToolCallGuard.RequestContext context = guard.begin(1L, "trace-1", 9500L, 3L);
        List<ToolCallback> wrapped = guard.wrapAll(List.of(delegate));
        for (int i = 0; i < 5; i++) {
            assertFalse(wrapped.get(0).call("{}").contains("TOOL_CALL_LIMIT"));
        }
        String limited = wrapped.get(0).call("{}");
        guard.end();

        assertTrue(limited.contains("TOOL_CALL_LIMIT"));
        assertTrue(limited.contains("工具调用已达上限"));
        assertTrue(guard.wasLimitHit(context));
        verify(delegate, times(5)).call(anyString());
        verify(auditService, times(1)).recordLimit(eq(1L), eq("trace-1"), eq(9500L), eq(3L),
                eq("erp_sale_order_query"), eq(6), eq(5));
    }

    @Test
    @DisplayName("正常 1-2 轮调用不受影响")
    void testNormalCallsUnaffected() {
        ToolCallback delegate = mock(ToolCallback.class);
        when(delegate.getToolDefinition()).thenReturn(DefaultToolDefinition.builder()
                .name("erp_stock_query").description("d").inputSchema("{}").build());
        when(delegate.call(anyString())).thenReturn("{\"total\":1,\"stocks\":[{\"product\":\"P\"}]}");

        guard.begin(1L, "trace-2", 9500L, 3L);
        ToolCallback wrapped = guard.wrapAll(List.of(delegate)).get(0);
        assertTrue(wrapped.call("{}").contains("stocks"));
        assertTrue(wrapped.call("{}").contains("stocks"));
        guard.end();

        verify(delegate, times(2)).call(anyString());
        verifyNoInteractions(auditService);
    }
}