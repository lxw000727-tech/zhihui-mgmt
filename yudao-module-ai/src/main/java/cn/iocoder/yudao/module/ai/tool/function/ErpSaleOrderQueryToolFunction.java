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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/**
 * 工具：销售订单查询
 *
 * 供 AI 助手查询 ERP 销售订单数据
 */
@Component("erp_sale_order_query")
public class ErpSaleOrderQueryToolFunction
        implements BiFunction<ErpSaleOrderQueryToolFunction.Request, ToolContext, ErpSaleOrderQueryToolFunction.Response> {

    @Resource
    private JdbcTemplate jdbcTemplate;
    @Resource
    private ToolDataScopeUtils dataScopeUtils;

    @Data
    @JsonClassDescription("查询ERP销售订单。可按客户名称、订单状态过滤，返回最近的订单列表与汇总统计")
    public static class Request {

        @JsonProperty(value = "customerName")
        @JsonPropertyDescription("客户名称关键词，模糊匹配，可为空")
        private String customerName;

        @JsonProperty(value = "status")
        @JsonPropertyDescription("审核状态：10未审核 20已审核，为空则查全部")
        private Integer status;

        @JsonProperty(value = "limit")
        @JsonPropertyDescription("返回条数上限，默认10，最大50")
        private Integer limit;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Response {
        private Long total;
        private String summary;
        private List<Map<String, Object>> orders;
    }

    @Override
    public Response apply(Request request, ToolContext toolContext) {
        long tenantId = ToolTenantUtils.requireTenantId(toolContext);
        return TenantUtils.execute(tenantId, () -> {
            int limit = request.getLimit() == null ? 10 : Math.min(request.getLimit(), 50);
            StringBuilder where = new StringBuilder(" WHERE o.deleted = 0 AND o.tenant_id = ?");
            List<Object> args = new ArrayList<>();
            args.add(tenantId);
            if (dataScopeUtils != null) {
                ToolDataScopeUtils.appendDeptScope(where, args, dataScopeUtils.getDeptIds(toolContext), "o.dept_id");
            }
            if (request.getCustomerName() != null && !request.getCustomerName().isEmpty()) {
                where.append(" AND c.name LIKE ?");
                args.add(ToolStatusUtils.likeContains(request.getCustomerName()));
            }
            if (request.getStatus() != null) {
                where.append(" AND o.status = ?");
                args.add(request.getStatus());
            }
            String baseSql = " FROM erp_sale_order o LEFT JOIN erp_customer c ON c.id = o.customer_id AND c.tenant_id = o.tenant_id" + where;
            Long total = jdbcTemplate.queryForObject("SELECT COUNT(*)" + baseSql, Long.class, args.toArray());
            List<Map<String, Object>> distribution = jdbcTemplate.queryForList(
                    "SELECT o.status AS status, COUNT(*) AS cnt" + baseSql + " GROUP BY o.status", args.toArray());
            args.add(limit);
            List<Map<String, Object>> rawOrders = jdbcTemplate.queryForList(
                    "SELECT o.no AS orderNo, o.order_time AS orderDate, c.name AS customer, " +
                    "o.total_count AS totalQuantity, o.total_price AS totalAmount, o.status" + baseSql +
                    " ORDER BY o.id DESC LIMIT ?", args.toArray());
            List<Map<String, Object>> orders = new ArrayList<>(rawOrders.size());
            rawOrders.forEach(row -> {
                Map<String, Object> copy = new LinkedHashMap<>(row);
                copy.put("statusName", ToolStatusUtils.erpAuditStatusName(row.get("status")));
                orders.add(copy);
            });
            String distText = distribution.stream()
                    .map(row -> ToolStatusUtils.erpAuditStatusName(row.get("status")) + " " + row.get("cnt") + " 张")
                    .collect(Collectors.joining("、"));
            String summary = String.format("共 %d 张销售订单（全部匹配），其中 %s；以下返回最近 %d 张明细",
                    total == null ? 0 : total, distText.isEmpty() ? "无" : distText, orders.size());
            return new Response(total, summary, orders);
        });
    }
}