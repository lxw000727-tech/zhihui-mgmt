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
 * 工具：MES 生产工单查询
 *
 * 供 AI 助手查询生产工单进度、在制数量
 */
@Component("mes_work_order_query")
public class MesWorkOrderQueryToolFunction
        implements BiFunction<MesWorkOrderQueryToolFunction.Request, ToolContext, MesWorkOrderQueryToolFunction.Response> {

    @Resource
    private JdbcTemplate jdbcTemplate;

    @Data
    @JsonClassDescription("查询MES生产工单。可按工单状态过滤，返回工单列表与统计（如：今天有多少工单在制）")
    public static class Request {

        @JsonProperty(value = "status")
        @JsonPropertyDescription("工单状态：1已确认 2未开始 3进行中(在制) 4已完成 5已关闭，为空查全部")
        private Integer status;

        @JsonProperty(value = "keyword")
        @JsonPropertyDescription("工单编号或名称关键词，模糊匹配，可为空")
        private String keyword;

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
        private List<Map<String, Object>> workOrders;
    }

    @Override
    public Response apply(Request request, ToolContext toolContext) {
        Long tenantId = (Long) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_TENANT_ID);
        if (tenantId == null) {
            tenantId = 1L;
        }
        return TenantUtils.execute(tenantId, () -> {
            int limit = request.getLimit() == null ? 10 : Math.min(request.getLimit(), 50);
            StringBuilder where = new StringBuilder(" WHERE deleted = 0");
            if (request.getStatus() != null) {
                where.append(" AND status = ").append(request.getStatus());
            }
            if (request.getKeyword() != null && !request.getKeyword().isEmpty()) {
                where.append(" AND (code LIKE '%").append(request.getKeyword().replace("'", ""))
                        .append("%' OR name LIKE '%").append(request.getKeyword().replace("'", "")).append("%')");
            }
            Long total = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM mes_pro_work_order" + where, Long.class);
            // 各状态统计
            List<Map<String, Object>> statusCount = jdbcTemplate.queryForList(
                    "SELECT status, COUNT(*) AS cnt FROM mes_pro_work_order WHERE deleted = 0 GROUP BY status");
            List<Map<String, Object>> workOrders = jdbcTemplate.queryForList(
                    "SELECT code, name, quantity, quantity_produced AS produced, status, " +
                    "batch_code AS batchCode, request_date AS requestDate " +
                    "FROM mes_pro_work_order" + where + " ORDER BY id DESC LIMIT " + limit);
            String summary = String.format("共 %d 张工单%s。各状态分布：%s。返回最近 %d 张",
                    total,
                    request.getStatus() != null ? "（按状态过滤）" : "",
                    statusCount.stream()
                            .map(m -> "状态" + m.get("status") + ":" + m.get("cnt") + "张")
                            .reduce((a, b) -> a + "，" + b).orElse("无"),
                    workOrders.size());
            return new Response(total, summary, workOrders);
        });
    }
}
