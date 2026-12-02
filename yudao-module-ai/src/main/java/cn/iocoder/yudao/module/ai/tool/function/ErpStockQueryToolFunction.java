package cn.iocoder.yudao.module.ai.tool.function;

import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.ai.util.AiUtils;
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
        Long tenantId = (Long) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_TENANT_ID);
        if (tenantId == null) {
            tenantId = 1L;
        }
        return TenantUtils.execute(tenantId, () -> {
            int limit = request.getLimit() == null ? 15 : Math.min(request.getLimit(), 50);
            StringBuilder where = new StringBuilder(" WHERE s.deleted = 0");
            List<Object> args = new ArrayList<>();
            if (request.getProductName() != null && !request.getProductName().isEmpty()) {
                where.append(" AND p.name LIKE ?");
                args.add(ToolStatusUtils.likeContains(request.getProductName()));
            }
            if (request.getWarehouseName() != null && !request.getWarehouseName().isEmpty()) {
                where.append(" AND w.name LIKE ?");
                args.add(ToolStatusUtils.likeContains(request.getWarehouseName()));
            }
            String baseSql = " FROM erp_stock s " +
                    "LEFT JOIN erp_product p ON p.id = s.product_id " +
                    "LEFT JOIN erp_warehouse w ON w.id = s.warehouse_id " +
                    "LEFT JOIN erp_product_unit u ON u.id = p.unit_id" + where;
            Long total = jdbcTemplate.queryForObject("SELECT COUNT(*)" + baseSql, Long.class, args.toArray());
            java.math.BigDecimal sumCount = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(SUM(s.count),0)" + baseSql, java.math.BigDecimal.class, args.toArray());
            List<Map<String, Object>> stocks = jdbcTemplate.queryForList(
                    "SELECT p.name AS product, w.name AS warehouse, s.count AS quantity, u.name AS unit" + baseSql +
                            " ORDER BY s.count DESC LIMIT " + limit, args.toArray());
            String summary = String.format("共 %d 条库存记录，合计数量 %s。返回前 %d 条", total, sumCount, stocks.size());
            return new Response(total, summary, stocks);
        });
    }
}