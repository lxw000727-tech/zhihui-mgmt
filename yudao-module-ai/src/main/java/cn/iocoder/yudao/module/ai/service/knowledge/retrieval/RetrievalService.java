package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;

import java.util.List;

/**
 * 单路知识检索。两路实现：{@link VectorRetrievalService}（向量召回）与 {@link KeywordRetrievalService}（关键词召回）。
 *
 * 结果带三态 {@link RouteResult}：业务否定（权限/版本）与 infra 故障必须可区分，不得都表现为“空列表”。
 */
public interface RetrievalService {

    /**
     * 自带权限门禁的入口：未授权的库返回 EXCLUDED；编排器已预先授权时请用
     * {@link #retrieve(AuthorizedKnowledge, String, int)}，避免线程池内重复查库。
     *
     * @param knowledge 知识库（含 embedding 模型、topK、阈值、权限版本）
     * @param query     用户问题
     * @param topK      本路返回上限
     */
    RouteResult retrieve(AiKnowledgeDO knowledge, String query, int topK);

    /**
     * 已授权入口：只做引擎调用；infra 故障返回 INFRA_FAILED，未知异常原样上抛（走 INTERNAL）。
     */
    RouteResult retrieve(AuthorizedKnowledge authorized, String query, int topK);

    /**
     * 路标识，用于日志与验收
     */
    String route();
}
