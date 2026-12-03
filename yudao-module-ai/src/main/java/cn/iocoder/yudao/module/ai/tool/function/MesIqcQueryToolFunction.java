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

/**
 * 工具：来料检验（IQC）查询
 *
 * 供 AI 助手查询进料检验记录与合格情况
 */
@Component("mes_iqc_query")
public class MesIqcQueryToolFunction
        implements BiFunction<MesIqcQueryToolFunction.Request, ToolContext, MesIqcQueryToolFunction.Response> {

    @Resource
    private JdbcTemplate jdbcTemplate;
    @Resource
    private ToolDataScopeUtils dataScopeUtils;

    @Data
    @JsonClassDescription("查询MES来料检验(IQC)记录。可按检验单号、物料关键词过滤，返回检验结果与合格率统计")
    public static class Request {

        @JsonProperty(value = "keyword")
        @JsonPropertyDescription("检验单号或来源单号关键词，模糊匹配，可为空")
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
        private List<Map<String, Object>> records;
    }

    @Override
    public Response apply(Request request, ToolContext toolContext) {
        long tenantId = ToolTenantUtils.requireTenantId(toolContext);
        return TenantUtils.execute(tenantId, () -> {
            int limit = request.getLimit() == null ? 10 : Math.min(request.getLimit(), 50);
            StringBuilder where = new StringBuilder(" WHERE deleted = 0 AND tenant_id = ?");
            List<Object> args = new ArrayList<>();
            args.add(tenantId);
            if (dataScopeUtils != null) {
                ToolDataScopeUtils.appendDeptScope(where, args, dataScopeUtils.getDeptIds(toolContext), "dept_id");
            }
            if (request.getKeyword() != null && !request.getKeyword().isEmpty()) {
                String pattern = ToolStatusUtils.likeContains(request.getKeyword());
                where.append(" AND (code LIKE ? OR source_doc_code LIKE ?)");
                args.add(pattern);
                args.add(pattern);
            }
            String baseSql = " FROM mes_qc_iqc" + where;
            Long total = jdbcTemplate.queryForObject("SELECT COUNT(*)" + baseSql, Long.class, args.toArray());
            Map<String, Object> qualified = jdbcTemplate.queryForMap(
                    "SELECT COALESCE(SUM(qualified_quantity),0) AS q, COALESCE(SUM(check_quantity),0) AS c" + baseSql,
                    args.toArray());
            args.add(limit);
            List<Map<String, Object>> rawRecords = jdbcTemplate.queryForList(
                    "SELECT code, source_doc_code AS sourceDoc, received_quantity AS received, " +
                    "check_quantity AS checked, qualified_quantity AS qualified, unqualified_quantity AS unqualified, status" +
                    baseSql + " ORDER BY id DESC LIMIT ?", args.toArray());
            List<Map<String, Object>> records = new ArrayList<>(rawRecords.size());
            rawRecords.forEach(row -> {
                Map<String, Object> copy = new LinkedHashMap<>(row);
                copy.put("statusName", ToolStatusUtils.qcStatusName(row.get("status")));
                records.add(copy);
            });
            String summary;
            java.math.BigDecimal checked = (java.math.BigDecimal) qualified.get("c");
            java.math.BigDecimal qual = (java.math.BigDecimal) qualified.get("q");
            if (checked != null && checked.doubleValue() > 0) {
                double rate = qual.doubleValue() * 100.0 / checked.doubleValue();
                summary = String.format("共 %d 张IQC检验单，累计检验 %s 件，合格 %s 件，合格率 %.1f%%。返回最近 %d 张",
                        total == null ? 0 : total, checked, qual, rate, records.size());
            } else {
                summary = String.format("共 %d 张IQC检验单，暂无检验数量数据。返回最近 %d 张",
                        total == null ? 0 : total, records.size());
            }
            return new Response(total, summary, records);
        });
    }
}