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
 * 工具：个人考勤查询
 *
 * 供 AI 助手查询本人近期的考勤情况（迟到、缺卡、请假等）
 */
@Component("attendance_my_query")
public class AttendanceMyQueryToolFunction
        implements BiFunction<AttendanceMyQueryToolFunction.Request, ToolContext, AttendanceMyQueryToolFunction.Response> {

    @Resource
    private JdbcTemplate jdbcTemplate;

    @Data
    @JsonClassDescription("查询本人或指定员工的考勤统计（近30天）：正常、迟到、早退、缺卡、请假天数")
    public static class Request {

        @JsonProperty(value = "userId")
        @JsonPropertyDescription("用户编号。查询自己的考勤时不填")
        private Long userId;

        @JsonProperty(value = "days")
        @JsonPropertyDescription("查询最近多少天，默认30，最大90")
        private Integer days;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Response {
        private Long userId;
        private String summary;
        private Map<String, Object> statistics;
        private List<Map<String, Object>> abnormalRecords;
    }

    @Override
    public Response apply(Request request, ToolContext toolContext) {
        Long tenantId = (Long) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_TENANT_ID);
        if (tenantId == null) {
            tenantId = 1L;
        }
        return TenantUtils.execute(tenantId, () -> {
            // 拓普定制：强制仅查询本人考勤，忽略模型传入的 userId，防止越权查询他人考勤
            Long uid = new LoginUserExtractor().getLoginUserId(toolContext);
            if (uid == null) {
                return new Response(null, "无法识别当前登录用户，无法查询考勤", null, null);
            }
            int days = request.getDays() == null ? 30 : Math.min(request.getDays(), 90);
            List<Map<String, Object>> stats = jdbcTemplate.queryForList(
                    "SELECT day_status, COUNT(*) AS cnt FROM attendance_record " +
                    "WHERE user_id = ? AND deleted = 0 AND work_date >= CURDATE() - INTERVAL ? DAY " +
                    "GROUP BY day_status", uid, days);
            Map<String, Object> statistics = new java.util.HashMap<>();
            long total = 0;
            for (Map<String, Object> row : stats) {
                long cnt = ((Number) row.get("cnt")).longValue();
                total += cnt;
                String key = switch (((Number) row.get("day_status")).intValue()) {
                    case 0 -> "正常"; case 1 -> "迟到"; case 2 -> "早退";
                    case 3 -> "缺卡"; case 4 -> "旷工"; case 5 -> "请假"; default -> "其他";
                };
                statistics.put(key, cnt);
            }
            statistics.put("出勤天数", total);
            List<Map<String, Object>> abnormal = jdbcTemplate.queryForList(
                    "SELECT work_date AS date, day_status AS status, checkin_time AS checkin, checkout_time AS checkout " +
                    "FROM attendance_record WHERE user_id = ? AND deleted = 0 " +
                    "AND day_status IN (1,2,3,4) AND work_date >= CURDATE() - INTERVAL ? DAY " +
                    "ORDER BY work_date DESC LIMIT 10", uid, days);
            String summary = String.format("近 %d 天：出勤 %d 天，其中正常 %s、迟到 %s、早退 %s、缺卡 %s、请假 %s",
                    days, total,
                    statistics.getOrDefault("正常", 0), statistics.getOrDefault("迟到", 0),
                    statistics.getOrDefault("早退", 0), statistics.getOrDefault("缺卡", 0),
                    statistics.getOrDefault("请假", 0));
            return new Response(uid, summary, statistics, abnormal);
        });
    }

    /**
     * 从 ToolContext 提取当前登录用户
     */
    private static class LoginUserExtractor {
        Long getLoginUserId(ToolContext toolContext) {
            Object loginUser = toolContext.getContext().get(AiUtils.TOOL_CONTEXT_LOGIN_USER);
            if (loginUser instanceof cn.iocoder.yudao.framework.security.core.LoginUser lu) {
                return lu.getId();
            }
            return null;
        }
    }
}
