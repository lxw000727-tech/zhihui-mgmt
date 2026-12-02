package cn.iocoder.yudao.module.ai.tool.function;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.ai.util.AiUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.TOOL_TENANT_CONTEXT_MISSING;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * L195：5 个原生 SQL 工具的租户隔离（参数化 + 缺失上下文抛错）
 */
class ToolTenantIsolationTest {

    @Test
    @DisplayName("租户 100 上下文：销售工具 SQL 带 tenant_id 参数，参数首位为 100")
    void testSaleTenant100() {
        JdbcTemplate jdbc = mockTemplate();
        ErpSaleOrderQueryToolFunction function = inject(new ErpSaleOrderQueryToolFunction(), jdbc);
        ErpSaleOrderQueryToolFunction.Response response = function.apply(
                new ErpSaleOrderQueryToolFunction.Request(), context(100L));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForObject(sql.capture(), eq(Long.class), args.capture());
        assertTrue(sql.getValue().contains("o.tenant_id = ?"), sql.getValue());
        assertTrue(sql.getValue().contains("c.tenant_id = o.tenant_id"), sql.getValue());
        assertEquals(100L, ((Number) args.getValue()[0]).longValue());
        assertEquals(1L, response.getTotal());
    }

    @Test
    @DisplayName("租户 1 上下文：工单工具 SQL 带 tenant_id 参数，参数首位为 1")
    void testWorkOrderTenant1() {
        JdbcTemplate jdbc = mockTemplate();
        MesWorkOrderQueryToolFunction function = inject(new MesWorkOrderQueryToolFunction(), jdbc);
        function.apply(new MesWorkOrderQueryToolFunction.Request(), context(1L));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForObject(sql.capture(), eq(Long.class), args.capture());
        assertTrue(sql.getValue().contains("tenant_id = ?"), sql.getValue());
        assertEquals(1L, ((Number) args.getValue()[0]).longValue());
    }

    @Test
    @DisplayName("join 口径：销售/采购/库存关联表均带同租户条件")
    void testJoinTenantConditions() {
        JdbcTemplate saleJdbc = mockTemplate();
        inject(new ErpSaleOrderQueryToolFunction(), saleJdbc)
                .apply(new ErpSaleOrderQueryToolFunction.Request(), context(1L));
        ArgumentCaptor<String> saleSql = ArgumentCaptor.forClass(String.class);
        verify(saleJdbc).queryForObject(saleSql.capture(), eq(Long.class), any(Object[].class));
        assertTrue(saleSql.getValue().contains("c.tenant_id = o.tenant_id"), saleSql.getValue());

        JdbcTemplate purchaseJdbc = mockTemplate();
        inject(new ErpPurchaseOrderQueryToolFunction(), purchaseJdbc)
                .apply(new ErpPurchaseOrderQueryToolFunction.Request(), context(1L));
        ArgumentCaptor<String> purchaseSql = ArgumentCaptor.forClass(String.class);
        verify(purchaseJdbc).queryForObject(purchaseSql.capture(), eq(Long.class), any(Object[].class));
        assertTrue(purchaseSql.getValue().contains("s.tenant_id = o.tenant_id"), purchaseSql.getValue());

        JdbcTemplate stockJdbc = mockTemplate();
        inject(new ErpStockQueryToolFunction(), stockJdbc)
                .apply(new ErpStockQueryToolFunction.Request(), context(1L));
        ArgumentCaptor<String> stockSql = ArgumentCaptor.forClass(String.class);
        verify(stockJdbc, atLeastOnce()).queryForObject(stockSql.capture(), eq(Long.class), any(Object[].class));
        String stockCountSql = stockSql.getAllValues().get(0);
        assertTrue(stockCountSql.contains("p.tenant_id = s.tenant_id"), stockCountSql);
        assertTrue(stockCountSql.contains("w.tenant_id = s.tenant_id"), stockCountSql);
        assertTrue(stockCountSql.contains("u.tenant_id = p.tenant_id"), stockCountSql);
    }

    @Test
    @DisplayName("聚合口径：销售分组统计/库存 SUM 均带 tenant_id 参数")
    void testAggregateTenantConditions() {
        JdbcTemplate saleJdbc = mockTemplate();
        inject(new ErpSaleOrderQueryToolFunction(), saleJdbc)
                .apply(new ErpSaleOrderQueryToolFunction.Request(), context(9L));
        ArgumentCaptor<String> saleSql = ArgumentCaptor.forClass(String.class);
        verify(saleJdbc, atLeastOnce()).queryForList(saleSql.capture(), any(Object[].class));
        assertTrue(saleSql.getAllValues().stream().anyMatch(sql -> sql.contains("GROUP BY o.status")
                && sql.contains("o.tenant_id = ?")), saleSql.getAllValues().toString());

        JdbcTemplate stockJdbc = mockTemplate();
        inject(new ErpStockQueryToolFunction(), stockJdbc)
                .apply(new ErpStockQueryToolFunction.Request(), context(9L));
        ArgumentCaptor<String> stockSql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> stockArgs = ArgumentCaptor.forClass(Object[].class);
        verify(stockJdbc).queryForObject(stockSql.capture(), eq(BigDecimal.class), stockArgs.capture());
        assertTrue(stockSql.getValue().contains("SUM(s.count)"), stockSql.getValue());
        assertTrue(stockSql.getValue().contains("s.tenant_id = ?"), stockSql.getValue());
        assertEquals(9L, ((Number) stockArgs.getValue()[0]).longValue());
    }

    @Test
    @DisplayName("上下文缺失：5 个工具全部抛 TOOL_TENANT_CONTEXT_MISSING，禁止回退租户 1")
    void testMissingTenantThrows() {
        List<Runnable> calls = List.of(
                () -> inject(new ErpSaleOrderQueryToolFunction(), mockTemplate())
                        .apply(new ErpSaleOrderQueryToolFunction.Request(), context(null)),
                () -> inject(new ErpPurchaseOrderQueryToolFunction(), mockTemplate())
                        .apply(new ErpPurchaseOrderQueryToolFunction.Request(), context(null)),
                () -> inject(new ErpStockQueryToolFunction(), mockTemplate())
                        .apply(new ErpStockQueryToolFunction.Request(), context(null)),
                () -> inject(new MesWorkOrderQueryToolFunction(), mockTemplate())
                        .apply(new MesWorkOrderQueryToolFunction.Request(), context(null)),
                () -> inject(new MesIqcQueryToolFunction(), mockTemplate())
                        .apply(new MesIqcQueryToolFunction.Request(), context(null)));
        for (Runnable call : calls) {
            ServiceException ex = assertThrows(ServiceException.class, call::run);
            assertEquals(TOOL_TENANT_CONTEXT_MISSING.getCode(), ex.getCode());
        }
    }

    private static JdbcTemplate mockTemplate() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(1L);
        when(jdbc.queryForObject(anyString(), eq(BigDecimal.class), any(Object[].class))).thenReturn(BigDecimal.ZERO);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        when(jdbc.queryForMap(anyString(), any(Object[].class)))
                .thenReturn(Map.of("cnt", 1L, "amount", BigDecimal.ZERO, "q", BigDecimal.ZERO, "c", BigDecimal.ZERO));
        return jdbc;
    }

    private static ToolContext context(Long tenantId) {
        return tenantId == null ? new ToolContext(Map.of())
                : new ToolContext(Map.of(AiUtils.TOOL_CONTEXT_TENANT_ID, tenantId));
    }

    @SuppressWarnings("unchecked")
    private static <T> T inject(T target, JdbcTemplate jdbc) {
        ReflectionTestUtils.setField(target, "jdbcTemplate", jdbc);
        return target;
    }
}