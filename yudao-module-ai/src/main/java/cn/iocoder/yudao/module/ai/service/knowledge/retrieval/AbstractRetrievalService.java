package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyCode;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

/**
 * 单路检索模板：权限门禁 + 三态落定集中在此，子类只实现引擎调用 {@link #doRetrieve}。
 *
 * 规则：
 * <ul>
 * <li>业务否定（含版本未索引完成）→ {@link RouteResult#excluded}；</li>
 * <li>infra 故障（分类器可判定）→ {@link RouteResult#infraFailed}；权限校验阶段的 DB 异常同样按 infra 处理，
 *   不得降级成业务否定；</li>
 * <li>未知异常、不变量、配置错误 → 原样上抛（INTERNAL / 稳定不变量码），不落任何否定码。</li>
 * </ul>
 */
@Slf4j
public abstract class AbstractRetrievalService implements RetrievalService {

    @Resource
    private KnowledgePermissionService knowledgePermissionService;

    @Override
    public final RouteResult retrieve(AiKnowledgeDO knowledge, String query, int topK) {
        LoginUser loginUser = SecurityFrameworkUtils.getLoginUser();
        AuthorizedKnowledge authorized;
        try {
            authorized = knowledgePermissionService.authorize(knowledge, loginUser);
        } catch (KnowledgeFilterDeniedException ex) {
            // 业务否定：库不可见（不存在/未绑定/无部门/版本未索引完成），零引擎调用
            logDenial(knowledge == null ? null : knowledge.getId(), ex.getDenyCode());
            return RouteResult.excluded(ex.getReasonCode());
        } catch (RuntimeException ex) {
            // 权限校验自身的 DB 故障属 infra，不得伪装成“库不可见”
            Classification classification = classifyPermissionFailure(ex);
            if (classification != null) {
                log.error("[retrieve][{}][权限校验基础设施失败] knowledge={} code={} cause={}", route(),
                        knowledge == null ? null : knowledge.getId(), classification.code(),
                        classification.cause(), ex);
                return RouteResult.infraFailed(classification.code(), classification.cause(),
                        "PERMISSION: " + ex);
            }
            throw ex;
        }
        return retrieve(authorized, query, topK);
    }

    @Override
    public final RouteResult retrieve(AuthorizedKnowledge authorized, String query, int topK) {
        try {
            return RouteResult.ok(doRetrieve(authorized, query, topK));
        } catch (Exception ex) {
            Classification classification = RetrievalExceptionClassifier.classifyDetailed(ex);
            if (classification == null) {
                if (ex instanceof RuntimeException runtimeException) {
                    throw runtimeException; // 未知异常：走稳定 INTERNAL
                }
                throw new IllegalStateException("检索引擎抛出未分类的受检异常 route=" + route(), ex);
            }
            log.error("[retrieve][{}][引擎基础设施失败] knowledge={} code={} cause={} err={}", route(),
                    authorized.knowledge().getId(), classification.code(), classification.cause(), ex.toString());
            return RouteResult.infraFailed(classification.code(), classification.cause(), ex.toString());
        }
    }

    /**
     * 只做引擎调用。infra 故障可直接抛给分类器；能自行判定类别时抛 {@link RetrievalEngineException}。
     */
    protected abstract List<RetrievalHit> doRetrieve(AuthorizedKnowledge authorized, String query, int topK)
            throws Exception;

    /** 权限校验阶段只认资源失败/超时两类 infra；SQL 语法等编程错误不上榜。 */
    static Classification classifyPermissionFailure(RuntimeException ex) {
        Classification classification = RetrievalExceptionClassifier.classifyDetailed(ex);
        if (classification == null) {
            return null;
        }
        RetrievalInfraCode code = classification.code();
        return code == RetrievalInfraCode.INFRA_UNAVAILABLE || code == RetrievalInfraCode.RETRIEVAL_TIMEOUT
                ? classification : null;
    }

    private static void logDenial(Long knowledgeId, KnowledgeDenyCode denyCode) {
        if ("ERROR".equals(denyCode.logLevel())) {
            log.error("[retrieve][DENY] knowledge={} reason={}", knowledgeId, denyCode.code());
        } else {
            log.warn("[retrieve][DENY] knowledge={} reason={}", knowledgeId, denyCode.code());
        }
    }
}
