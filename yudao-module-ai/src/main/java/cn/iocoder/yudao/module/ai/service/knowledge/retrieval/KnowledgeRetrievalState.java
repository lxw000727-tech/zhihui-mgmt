package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

/**
 * 知识库检索三态（钉死的对外模型）：
 * <ul>
 * <li>ALLOW——检索成功；部分路 infra 失败但仍有结果时 incomplete=true，仍属 ALLOW；</li>
 * <li>DENY——业务否定（权限/版本排除、正常无命中），不置 incomplete，对外表现为空；</li>
 * <li>ERROR——基础设施故障（全候选失败，或部分失败且无结果）或不变量被破坏，对外返回稳定错误码。</li>
 * </ul>
 * 基础设施错误不得降级成 DENY；未知异常走框架稳定 INTERNAL（HTTP 500），不落任何否定码。
 */
public enum KnowledgeRetrievalState {
    ALLOW,
    DENY,
    ERROR
}
