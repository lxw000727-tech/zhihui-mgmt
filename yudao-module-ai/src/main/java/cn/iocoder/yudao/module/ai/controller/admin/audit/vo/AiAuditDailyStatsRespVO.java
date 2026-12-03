package cn.iocoder.yudao.module.ai.controller.admin.audit.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
@Schema(description = "AI 审计按日聚合 Response VO")
public class AiAuditDailyStatsRespVO {

    @Schema(description = "日期 yyyy-MM-dd")
    private String date;
    @Schema(description = "调用总数")
    private Long totalCalls;
    @Schema(description = "独立用户数")
    private Long distinctUsers;
    @Schema(description = "拒答数（敏感拦截 + 域外拒绝）")
    private Long refusedCount;
    @Schema(description = "按审计类型计数（表内实际字段）")
    private Map<String, Long> auditTypeCounts = new LinkedHashMap<>();
    @Schema(description = "按工具计数；当前审计表无 tool_name，固定为空")
    private Map<String, Long> toolCounts = new LinkedHashMap<>();
    @Schema(description = "当前审计表无法支撑的指标")
    private List<String> unsupportedMetrics;
}
