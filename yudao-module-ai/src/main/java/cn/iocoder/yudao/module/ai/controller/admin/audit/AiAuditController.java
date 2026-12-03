package cn.iocoder.yudao.module.ai.controller.admin.audit;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ai.controller.admin.audit.vo.AiAuditDailyStatsRespVO;
import cn.iocoder.yudao.module.ai.service.audit.AiAuditDailyStatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - AI 审计")
@RestController
@RequestMapping("/ai/audit")
public class AiAuditController {

    @Resource
    private AiAuditDailyStatsService auditDailyStatsService;

    @GetMapping("/daily-stats")
    @Operation(summary = "AI 审计按日聚合（仅当前租户）")
    @PreAuthorize("@ss.hasPermission('ai:audit:query')")
    public CommonResult<List<AiAuditDailyStatsRespVO>> dailyStats(
            @Parameter(description = "开始日期 yyyy-MM-dd") @RequestParam("startDate")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @Parameter(description = "结束日期 yyyy-MM-dd") @RequestParam("endDate")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return success(auditDailyStatsService.getDailyStats(startDate, endDate));
    }
}
