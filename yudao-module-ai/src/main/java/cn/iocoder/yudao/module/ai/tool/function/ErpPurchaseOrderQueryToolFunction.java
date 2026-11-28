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

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * 工具：采购订单查询
 *
 * 供 AI 助手查询 ERP 采购订单
 */
@Component("erp_purchase_order_query")
public class ErpPurchaseOrderQueryToolFunction
        implements BiFunction<ErpPurchaseOrderQueryToolFunction.Request, ToolContext, ErpPurchaseOrderQueryToolFunction.Response> {

    @Resource
    private JdbcTemplate jdbcTemplate;

    @Data
    @JsonClassDescription("查询ERP采购订单。可按供应商名称、审批状态过滤，返回订单列表与汇总")
    public static class Request {

        @JsonProperty(value = "supplierName")
        @JsonPropertyDescription("供应商名称关键词，模糊匹配，可为空")
        private String supplierName;

        @JsonProperty(value = "status")
        @JsonPropertyDescription("审批状态：10未审批 20审批中 21审批通过 22审批未通过，为空则查全部")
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
        Long tenantId = (Long) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_TENANT_ID);
        if (tenantId == null) {
            tenantId = 1L;
        }
        return TenantUtils.execute(tenantId, () -> {
            int limit = request.getLimit() == null ? 10 : Math.min(request.getLimit(), 50);
            StringBuilder where = new StringBuilder(" WHERE o.deleted = 0");
            if (request.getSupplierName() != null && !request.getSupplierName().isEmpty()) {
                where.append(" AND s.name LIKE '%").append(request.getSupplierName().replace("'", "")).append("%'");
            }
            if (request.getStatus() != null) {
                where.append(" AND o.status = ").append(request.getStatus());
            }
            String baseSql = " FROM erp_purchase_order o LEFT JOIN erp_supplier s ON s.id = o.supplier_id" + where;
            Long total = jdbcTemplate.queryForObject("SELECT COUNT(*)" + baseSql, Long.class);
            Map<String, Object> sum = jdbcTemplate.queryForMap(
                    "SELECT COUNT(*) AS cnt, COALESCE(SUM(o.total_price),0) AS amount" + baseSql);
            List<Map<String, Object>> orders = jdbcTemplate.queryForList(
                    "SELECT o.no, o.order_time AS orderTime, s.name AS supplier, " +
                    "o.total_count AS totalQuantity, o.total_price AS totalAmount, o.status" + baseSql +
                    " ORDER BY o.id DESC LIMIT " + limit);
            String summary = String.format("共 %d 张采购订单，合计金额 %s 元。返回最近 %d 张",
                    total, sum.get("amount"), orders.size());
            return new Response(total, summary, orders);
        });
    }
}
