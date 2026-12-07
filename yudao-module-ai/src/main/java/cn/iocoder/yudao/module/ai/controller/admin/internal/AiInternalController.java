package cn.iocoder.yudao.module.ai.controller.admin.internal;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.controller.admin.internal.vo.AiInternalVOs;
import cn.iocoder.yudao.module.ai.framework.internal.AiInternalProperties;
import cn.iocoder.yudao.module.ai.service.chat.AiBizDataQueryService;
import cn.iocoder.yudao.module.ai.service.chat.AiChatObservabilityService;
import cn.iocoder.yudao.module.ai.service.chat.AiSensitiveGuard;
import cn.iocoder.yudao.module.ai.service.chat.guard.AiChatQuotaService;
import cn.iocoder.yudao.module.ai.service.internal.AiInternalIdempotencyService;
import cn.iocoder.yudao.module.ai.service.internal.AiInternalRecallService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * AI 内部端点（阶段三第 9 部分，方案 A）。
 *
 * <p><b>安全</b>：路径由独立 Security 链保护（要求 {@code AI_INTERNAL} 权限 + 令牌 + HMAC 签名），
 * 不挂菜单、不使用 {@code permitAll}、终端用户无法直连。
 *
 * <p><b>复用</b>：四个端点全部调用 Java 现有服务实现，不在 Python 侧复制任何规则/词表/计数。
 *
 * @author 智慧管理平台
 */
@Tag(name = "管理后台 - AI 内部编排端点（服务间）")
@RestController
@RequestMapping("/ai/internal")
@Validated
@Slf4j
public class AiInternalController {

    @Resource
    private AiChatQuotaService chatQuotaService;
    @Resource
    private AiBizDataQueryService bizDataQueryService;
    @Resource
    private AiSensitiveGuard sensitiveGuard;
    @Resource
    private AiChatObservabilityService observabilityService;
    @Resource
    private AiInternalRecallService recallService;
    @Resource
    private AiInternalIdempotencyService idempotencyService;
    @Resource
    private AiInternalProperties internalProperties;
    @Resource
    private JdbcTemplate jdbcTemplate;

    /**
     * 配额：按 requestId 幂等，双跑只计一次。
     */
    @PostMapping("/chat/quota/increment")
    @Operation(summary = "内部-配额计数（requestId 幂等）")
    public CommonResult<AiInternalVOs.QuotaResp> incrementQuota(
            @Valid @RequestBody AiInternalVOs.QuotaReq req) {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        Long userId = cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId();
        AiInternalVOs.QuotaResp resp = new AiInternalVOs.QuotaResp();
        if (!idempotencyService.tryAcquire(tenantId, req.getRequestId(), "quota")) {
            resp.setDuplicated(true);
            resp.setCounted(false);
            return success(resp);
        }
        // 复用既有 Redis 原子计数（Python 不另起一套）
        chatQuotaService.checkAndIncrement(tenantId, userId);
        resp.setDuplicated(false);
        resp.setCounted(true);
        return success(resp);
    }

    /**
     * 前置：域分类 + 敏感词 + 业务数据查询，全部复用 Java 现有实现。
     */
    @PostMapping("/chat/precheck")
    @Operation(summary = "内部-前置检查（域分类/敏感词/业务数据）")
    public CommonResult<AiInternalVOs.PrecheckResp> precheck(
            @Valid @RequestBody AiInternalVOs.PrecheckReq req) {
        Long userId = cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId();
        AiInternalVOs.PrecheckResp resp = new AiInternalVOs.PrecheckResp();
        resp.setDomain(bizDataQueryService.classifyDomain(req.getContent()));

        AiSensitiveGuard.SensitiveNotice notice = sensitiveGuard.check(req.getContent(), userId);
        AiInternalVOs.Sensitive sensitive = new AiInternalVOs.Sensitive();
        sensitive.setHit(notice != null);
        if (notice != null) {
            sensitive.setCategory(notice.category());
            sensitive.setNotice(notice.content());
        }
        resp.setSensitive(sensitive);

        AiBizDataQueryService.BizQueryResult biz = bizDataQueryService.query(req.getContent(), userId);
        AiInternalVOs.BizData bizData = new AiInternalVOs.BizData();
        bizData.setType(biz.type().name());
        bizData.setText(biz.text());
        resp.setBizData(bizData);
        return success(resp);
    }

    /**
     * 召回：双路原始候选（不 RRF / 不 rerank / 不截 top5）。
     */
    @PostMapping("/knowledge/recall")
    @Operation(summary = "内部-双路原始候选召回（融合与重排由 Python 完成）")
    public CommonResult<AiInternalVOs.RecallResp> recall(@Valid @RequestBody AiInternalVOs.RecallReq req) {
        int topK = req.getTopKPerRoute() == null ? internalProperties.getPerRouteTopK() : req.getTopKPerRoute();
        return success(recallService.recall(req.getKnowledgeIds(), req.getContent(), topK,
                Boolean.TRUE.equals(req.getIncludeStages())));
    }

    /**
     * 审计：写 Java 侧同一张可观测表，区分 backend 与 live/shadow。
     */
    @PostMapping("/chat/audit")
    @Operation(summary = "内部-审计回写（区分 backend 与 live/shadow）")
    public CommonResult<AiInternalVOs.AuditResp> audit(@Valid @RequestBody AiInternalVOs.AuditReq req) {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        Long userId = cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId();
        AiInternalVOs.AuditResp resp = new AiInternalVOs.AuditResp();
        if (!idempotencyService.tryAcquire(tenantId, req.getRequestId(), "audit")) {
            resp.setRecorded(false);
            return success(resp);
        }
        // 复用既有记录方法（写 ai_chat_observability）
        observabilityService.record(req.getTraceId(), userId, req.getConversationId(),
                req.getDomain(), req.getSensitiveResult(),
                nz(req.getInputTokens()), nz(req.getOutputTokens()),
                nz(req.getIntentMs()), nz(req.getSensitiveMs()), nz(req.getRetrieveMs()),
                nz(req.getGenerateMs()), nz(req.getAuditMs()),
                Boolean.TRUE.equals(req.getRefused()), req.getRefusalReason());
        // 补齐 backend / run_mode（新增列；默认 java/live）
        // observabilityService 内部插入时未带这两列，这里按 traceId 回填，避免改动既有写入路径
        jdbcTemplate.update("UPDATE ai_chat_observability SET backend = ?, run_mode = ? "
                        + "WHERE tenant_id = ? AND trace_id = ? AND deleted = 0",
                blankToDefault(req.getBackend(), "python"),
                blankToDefault(req.getRunMode(), "live"), tenantId, req.getTraceId());
        resp.setRecorded(true);
        return success(resp);
    }

    private static int nz(Integer value) {
        return value == null ? 0 : value;
    }

    private static long nz(Long value) {
        return value == null ? 0L : value;
    }

    private static String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

}