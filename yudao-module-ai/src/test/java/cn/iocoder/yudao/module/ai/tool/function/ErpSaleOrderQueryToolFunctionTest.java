package cn.iocoder.yudao.module.ai.tool.function;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.ai.util.AiUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * L159：销售订单工具 —— 状态名/分布口径/参数化 LIKE
 */
class ErpSaleOrderQueryToolFunctionTest extends BaseMockitoUnitTest {

    @InjectMocks
    private ErpSaleOrderQueryToolFunction function;

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("summary 按全部匹配订单 GROUP BY 分布；每行补 statusName；未知状态标 UNKNOWN")
    void testDistributionAndStatusName() {
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(2L);
        when(jdbcTemplate.queryForList(startsWith("SELECT o.status AS status"), any(Object[].class)))
                .thenReturn(List.of(Map.of("status", 10, "cnt", 1L), Map.of("status", 20, "cnt", 1L)));
        Map<String, Object> row1 = new LinkedHashMap<>();
        row1.put("orderNo", "SO1");
        row1.put("status", 10);
        Map<String, Object> row2 = new LinkedHashMap<>();
        row2.put("orderNo", "SO2");
        row2.put("status", 99);
        when(jdbcTemplate.queryForList(startsWith("SELECT o.no AS orderNo"), any(Object[].class)))
                .thenReturn(List.of(row1, row2));

        ErpSaleOrderQueryToolFunction.Response response = function.apply(
                new ErpSaleOrderQueryToolFunction.Request(), toolContext());

        assertEquals(2L, response.getTotal());
        assertTrue(response.getSummary().contains("共 2 张销售订单（全部匹配）"), response.getSummary());
        assertTrue(response.getSummary().contains("未审核 1 张"), response.getSummary());
        assertTrue(response.getSummary().contains("已审核 1 张"), response.getSummary());
        assertEquals("未审核", response.getOrders().get(0).get("statusName"));
        assertEquals("99(UNKNOWN)", response.getOrders().get(1).get("statusName"));
    }

    @Test
    @DisplayName("customerName LIKE 使用占位符参数，并转义 %、_、\\")
    void testCustomerNameParameterizedAndEscaped() {
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        ErpSaleOrderQueryToolFunction.Request request = new ErpSaleOrderQueryToolFunction.Request();
        request.setCustomerName("A%B_C\\D");
        function.apply(request, toolContext());

        ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).queryForObject(startsWith("SELECT COUNT(*)"), eq(Long.class), argsCaptor.capture());
        Object[] args = argsCaptor.getValue();
        assertEquals(2, args.length);
        assertEquals(1L, ((Number) args[0]).longValue());
        assertEquals("%A\\%B\\_C\\\\D%", args[1]);
    }

    private static ToolContext toolContext() {
        return new ToolContext(Map.of(AiUtils.TOOL_CONTEXT_TENANT_ID, 1L));
    }
}