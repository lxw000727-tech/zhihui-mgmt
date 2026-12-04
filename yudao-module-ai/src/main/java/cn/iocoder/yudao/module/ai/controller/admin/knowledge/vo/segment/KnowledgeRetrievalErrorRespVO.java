package cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.segment;

import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.InfraCause;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRetrievalState;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 知识库检索错误响应 schema（OpenAPI 锁定用）。
 *
 * <p>HTTP 状态与业务码一一对应：DENY→403、不变量→500、ERROR(infra)→503。
 * 消息一律为固定文案，不含上游异常、租户号或引擎细节。
 *
 * <p>ERROR(infra) 的调用方契约：响应带 {@code Cache-Control: no-store}，**不得缓存**；
 * 客户端**不得把 ERROR 转成空列表**（空列表只表示 DENY）；{@link #partialFailure} 给出
 * 失败源数与“成功但为空”的源数，便于区分“确实无匹配”与“有源没查到”。
 */
@Schema(description = "管理后台 - 知识库检索错误响应")
@Data
public class KnowledgeRetrievalErrorRespVO {

    @Schema(description = "三态：DENY=业务否定；ERROR=基础设施故障或不变量被破坏", requiredMode = Schema.RequiredMode.REQUIRED,
            allowableValues = {"DENY", "ERROR"})
    private KnowledgeRetrievalState state;

    @Schema(description = "稳定业务码；码值见知识库检索错误映射矩阵，不允许新增未登记码", requiredMode = Schema.RequiredMode.REQUIRED,
            allowableValues = {"1040004004", "1040004005", "1040004006", "1040004007", "1040004008",
                    "1040004009", "1040004010", "1040004011", "1040004012", "403"})
    private Integer code;

    @Schema(description = "固定文案（不回显上游细节）", requiredMode = Schema.RequiredMode.REQUIRED, example = "知识库检索暂不可用，请稍后重试")
    private String msg;

    @Schema(description = "是否可重试：超时/限流/过载/不可用为 true；鉴权失败/响应异常/不变量/否定为 false；"
            + "原因为 UNKNOWN 时一律 false（不承诺自动重试，至多有限退避）")
    private Boolean retryable;

    @Schema(description = "部分失败信息：仅在 ERROR(infra) 时返回")
    private PartialFailure partialFailure;

    @Schema(description = "部分失败明细")
    @Data
    public static class PartialFailure {

        @Schema(description = "失败源数（发生 infra 故障的引擎调用数）", example = "1")
        private Integer failedSources;

        @Schema(description = "成功但为空的源数（引擎正常返回、但没有命中）", example = "1")
        private Integer emptySucceededSources;

        @Schema(description = "原因维度：timeout/rate_limited/auth_failed/empty_response/bad_response/"
                + "connection/server_error/io/overloaded/unknown")
        private InfraCause cause;

        @Schema(description = "是否可重试；unknown 原因恒为 false")
        private Boolean retryable;
    }
}