package cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.segment;

import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRetrievalState;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 知识库检索错误响应 schema（OpenAPI 锁定用）。
 *
 * <p>HTTP 状态与业务码一一对应：DENY→403、不变量→500、ERROR(infra)→503。
 * 消息一律为固定文案，不含上游异常、租户号或引擎细节。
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

    @Schema(description = "是否可重试：超时/限流/过载/不可用为 true；鉴权失败/响应异常/不变量/否定为 false")
    private Boolean retryable;
}