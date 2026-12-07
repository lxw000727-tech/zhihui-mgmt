package cn.iocoder.yudao.module.ai.controller.admin.internal.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 内部端点 DTO 集合（阶段三第 9 部分）。
 *
 * @author 智慧管理平台
 */
public class AiInternalVOs {

    @Schema(description = "内部-配额 Request")
    @Data
    public static class QuotaReq {
        @Schema(description = "请求编号（幂等键）", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        private String requestId;
    }

    @Schema(description = "内部-配额 Response")
    @Data
    public static class QuotaResp {
        private boolean counted;
        private boolean duplicated;
    }

    @Schema(description = "内部-前置 Request")
    @Data
    public static class PrecheckReq {
        @NotBlank
        private String content;
        @NotBlank
        private String requestId;
    }

    @Schema(description = "内部-前置 Response")
    @Data
    public static class PrecheckResp {
        /** 规则域分类结果（与 Java 内部 classifyDomain 同源） */
        private String domain;
        /** 敏感命中：命中时 refused=true，notice 为定向提示 */
        private Sensitive sensitive;
        /** 业务数据：type=NONE/DENY/DATA */
        private BizData bizData;
    }

    @Schema(description = "敏感命中")
    @Data
    public static class Sensitive {
        private boolean hit;
        private String category;
        private String notice;
    }

    @Schema(description = "业务数据")
    @Data
    public static class BizData {
        private String type;
        private String text;
    }

    @Schema(description = "内部-召回 Request")
    @Data
    public static class RecallReq {
        @NotEmpty
        private List<Long> knowledgeIds;
        @NotBlank
        private String content;
        @NotBlank
        private String requestId;
        /** 单路 topK，缺省取配置 20 */
        private Integer topKPerRoute;
        /** 是否附带 Java 侧 RRF/rerank 基准（用于三层对齐，默认 false） */
        private Boolean includeStages;
    }

    @Schema(description = "内部-召回 Response")
    @Data
    public static class RecallResp {
        /** 每库两路原始候选（未 RRF、未 rerank、未截 top5） */
        private List<KnowledgeRoutes> routes;
        /** 被权限/版本排除的库 */
        private List<Long> excludedKnowledgeIds;
        /** 三态账本摘要 */
        private Map<String, Object> outcome;
        /** 仅 includeStages=true 时返回：Java 侧 RRF 与 rerank 基准 */
        private List<StageResult> stages;
    }

    @Schema(description = "单库双路原始候选")
    @Data
    public static class KnowledgeRoutes {
        private Long knowledgeId;
        private List<Hit> keyword;
        private List<Hit> vector;
    }

    @Schema(description = "原始候选")
    @Data
    public static class Hit {
        private Long segmentId;
        private double score;
        private int rank;
        private String route;
        /** 段落正文（供 Python 组装 Prompt 与 rerank，避免再回表） */
        private String content;
    }

    @Schema(description = "Java 侧基准（三层对齐用）")
    @Data
    public static class StageResult {
        private Long knowledgeId;
        /** RRF 后顺序（segmentId 列表） */
        private List<Long> rrfOrder;
        /** rerank 后前 5（segmentId 列表） */
        private List<Long> rerankTop;
    }

    @Schema(description = "内部-审计 Request")
    @Data
    public static class AuditReq {
        @NotBlank
        private String traceId;
        private Long conversationId;
        private String domain;
        private String sensitiveResult;
        private Integer inputTokens;
        private Integer outputTokens;
        private Long intentMs;
        private Long sensitiveMs;
        private Long retrieveMs;
        private Long generateMs;
        private Long auditMs;
        private Boolean refused;
        private String refusalReason;
        /** java / python */
        private String backend;
        /** live / shadow；shadow 不进正式统计 */
        private String runMode;
        @NotBlank
        private String requestId;
    }

    @Schema(description = "内部-审计 Response")
    @Data
    public static class AuditResp {
        private boolean recorded;
    }

}