package cn.iocoder.yudao.module.ai.tool.function;

import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import jakarta.annotation.Resource;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * 工具：库存查询
 *
 * 供 AI 助手查询 ERP 库存（按仓库/物料名称）
 */
@Component("erp_stock_query")
public class ErpStockQueryToolFunction
        implements BiFunction<ErpStockQueryToolFunction.Request, ToolContext, ErpStockQueryToolFunction.Response> {

    @Resource
    private JdbcTemplate jdbcTemplate;
    @Resource
    private ToolDataScopeUtils dataScopeUtils;

    @Data
    @JsonClassDescription("查询ERP库存数量。可按物料名称、仓库名称过滤，返回库存明细与汇总")
    public static class Request {

        @JsonProperty(value = "productName")
        @JsonPropertyDescription("物料/产品名称关键词，模糊匹配，可为空")
        private String productName;

        @JsonProperty(value = "warehouseName")
        @JsonPropertyDescription("仓库名称关键词，模糊匹配，可为空")
        private String warehouseName;

        @JsonProperty(value = "limit")
        @JsonPropertyDescription("返回条数上限，默认15，最大50")
        private Integer limit;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Response {
        private Long total;
        private String summary;
        private List<Map<String, Object>> stocks;
    }

    @Override
    public Response apply(Request request, ToolContext toolContext) {
        long tenantId = ToolTenantUtils.requireTenantId(toolContext);
        return TenantUtils.execute(tenantId, () -> {
            int limit = request.getLimit() == null ? 15 : Math.min(request.getLimit(), 50);
            StringBuilder where = new StringBuilder(" WHERE s.deleted = 0 AND s.tenant_id = ?");
            List<Object> args = new ArrayList<>();
            args.add(tenantId);
            if (dataScopeUtils != null) {
                ToolDataScopeUtils.appendDeptScope(where, args, dataScopeUtils.getDeptIds(toolContext), "s.dept_id");
            }
            if (request.getProductName() != null && !request.getProductName().isEmpty()) {
                where.append(" AND p.name LIKE ?");
                args.add(ToolStatusUtils.likeContains(request.getProductName()));
            }
            if (request.getWarehouseName() != null && !request.getWarehouseName().isEmpty()) {
                where.append(" AND w.name LIKE ?");
                args.add(ToolStatusUtils.likeContains(request.getWarehouseName()));
            }
            String baseSql = " FROM erp_stock s " +
                    "LEFT JOIN erp_product p ON p.id = s.product_id AND p.tenant_id = s.tenant_id " +
                    "LEFT JOIN erp_warehouse w ON w.id = s.warehouse_id AND w.tenant_id = s.tenant_id " +
                    "LEFT JOIN erp_product_unit u ON u.id = p.unit_id AND u.tenant_id = p.tenant_id" + where;
            Long total = jdbcTemplate.queryForObject("SELECT COUNT(*)" + baseSql, Long.class, args.toArray());
            java.math.BigDecimal sumCount = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(SUM(s.count),0)" + baseSql, java.math.BigDecimal.class, args.toArray());
            args.add(limit);
            List<Map<String, Object>> stocks = jdbcTemplate.queryForList(
                    "SELECT p.name AS product, w.name AS warehouse, s.count AS quantity, u.name AS unit" + baseSql +
                            " ORDER BY s.count DESC LIMIT ?", args.toArray());
            String summary = String.format("共 %d 条库存记录，合计数量 %s。返回前 %d 条", total, sumCount, stocks.size());
            return new Response(total, summary, stocks);
        });
    }
}