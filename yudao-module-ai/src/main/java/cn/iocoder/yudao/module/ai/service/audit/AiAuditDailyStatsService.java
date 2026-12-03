package cn.iocoder.yudao.module.ai.service.audit;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.controller.admin.audit.vo.AiAuditDailyStatsRespVO;
import jakarta.annotation.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.AUDIT_DATE_RANGE_INVALID;

/**
 * AI 审计按日聚合。
 *
 * 口径只使用 ai_query_audit 实际存在的字段：create_time/user_id/audit_type。
 * 表内没有 tool_name/截断/迭代上限/配额拒绝字段，这些指标不编造，返回 unsupportedMetrics。
 */
@Service
public class AiAuditDailyStatsService {

    private static final int MAX_DAYS = 92;

    @Resource
    private JdbcTemplate jdbcTemplate;

    public List<AiAuditDailyStatsRespVO> getDailyStats(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || startDate.isAfter(endDate)
                || ChronoUnit.DAYS.between(startDate, endDate) > MAX_DAYS) {
            throw exception(AUDIT_DATE_RANGE_INVALID, MAX_DAYS);
        }
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        List<Map<String, Object>> totals = jdbcTemplate.queryForList(
                "SELECT DATE(create_time) AS day, COUNT(*) AS total, COUNT(DISTINCT user_id) AS users, " +
                        "SUM(CASE WHEN audit_type IN ('AI_BIZ_DENY','AI_SENSITIVE_REFUSAL') THEN 1 ELSE 0 END) AS refused " +
                        "FROM ai_query_audit WHERE tenant_id = ? AND deleted = 0 " +
                        "AND create_time >= ? AND create_time < DATE_ADD(?, INTERVAL 1 DAY) " +
                        "GROUP BY DATE(create_time) ORDER BY day",
                tenantId, startDate, endDate);
        Map<String, Map<String, Long>> typeCounts = new LinkedHashMap<>();
        List<Map<String, Object>> typeRows = jdbcTemplate.queryForList(
                "SELECT DATE(create_time) AS day, audit_type, COUNT(*) AS cnt " +
                        "FROM ai_query_audit WHERE tenant_id = ? AND deleted = 0 " +
                        "AND create_time >= ? AND create_time < DATE_ADD(?, INTERVAL 1 DAY) " +
                        "GROUP BY DATE(create_time), audit_type ORDER BY day",
                tenantId, startDate, endDate);
        for (Map<String, Object> row : typeRows) {
            typeCounts.computeIfAbsent(String.valueOf(row.get("day")), k -> new LinkedHashMap<>())
                    .put(String.valueOf(row.get("audit_type")), ((Number) row.get("cnt")).longValue());
        }
        List<AiAuditDailyStatsRespVO> result = new ArrayList<>();
        for (Map<String, Object> row : totals) {
            AiAuditDailyStatsRespVO vo = new AiAuditDailyStatsRespVO();
            String day = String.valueOf(row.get("day"));
            vo.setDate(day);
            vo.setTotalCalls(((Number) row.get("total")).longValue());
            vo.setDistinctUsers(((Number) row.get("users")).longValue());
            vo.setRefusedCount(((Number) row.get("refused")).longValue());
            vo.setAuditTypeCounts(typeCounts.getOrDefault(day, new LinkedHashMap<>()));
            vo.setToolCounts(new LinkedHashMap<>());
            vo.setUnsupportedMetrics(List.of("toolCounts", "truncationCount",
                    "iterationLimitCount", "quotaRejectedCount"));
            result.add(vo);
        }
        return result;
    }
}
