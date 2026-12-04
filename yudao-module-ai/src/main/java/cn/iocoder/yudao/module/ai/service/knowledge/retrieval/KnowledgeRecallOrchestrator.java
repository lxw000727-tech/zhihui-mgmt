package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 多库双路召回编排器：候选库 → 逐库授权 → 双路检索 → 带回每库结果与请求级三态账本。
 *
 * <p>不变量：
 * <ul>
 * <li>排除项（权限/版本）在授权阶段判定，零引擎调用，只计入 outcome.excluded，永不计入失败与超时；</li>
 * <li>授权阶段的 DB 故障按 infra 记账（该库无法判定，不能算排除项）；不变量/配置/未知异常原样上抛；</li>
 * <li>引擎并发、超时预算、线程池策略由本类的执行策略决定（见 {@link #execute}），调用方只消费账本。</li>
 * </ul>
 */
@Slf4j
@Service
public class KnowledgeRecallOrchestrator {

    @Resource
    private KnowledgePermissionService knowledgePermissionService;
    /** 按 bean 名注入：字段名即 bean 名（存在两个 RetrievalService 实现） */
    @Resource
    private RetrievalService vectorRetrievalService;
    @Resource
    private RetrievalService keywordRetrievalService;

    public DualRouteRecall recall(List<RecallTarget> targets, String query, String mode) {
        RetrievalOutcome outcome = new RetrievalOutcome();
        LoginUser loginUser = SecurityFrameworkUtils.getLoginUser();
        Map<Long, AuthorizedKnowledge> authorizedTargets = new LinkedHashMap<>();
        // 1. 授权在请求线程完成：排除项在此短路，引擎调用不再查库
        for (RecallTarget target : targets) {
            AuthorizedKnowledge authorized = authorize(target.knowledge(), loginUser, outcome);
            if (authorized != null) {
                authorizedTargets.put(target.knowledge().getId(), authorized);
            }
        }
        // 2. 引擎调用
        Map<Long, KnowledgeRoutes> routes = new LinkedHashMap<>();
        for (RecallTarget target : targets) {
            AuthorizedKnowledge authorized = authorizedTargets.get(target.knowledge().getId());
            if (authorized == null) {
                continue;
            }
            KnowledgeRoutes knowledgeRoutes = execute(target, authorized, query, mode, outcome);
            if (knowledgeRoutes != null) {
                routes.put(target.knowledge().getId(), knowledgeRoutes);
            }
        }
        return new DualRouteRecall(routes, outcome);
    }

    /**
     * 执行单个候选库的两路检索并把结果记入账本；被整体跳过（如预算已尽）时返回 null，由执行策略自行记账。
     */
    protected KnowledgeRoutes execute(RecallTarget target, AuthorizedKnowledge authorized, String query, String mode,
                                      RetrievalOutcome outcome) {
        RouteResult vector = target.vectorEnabled(mode)
                ? vectorRetrievalService.retrieve(authorized, query, target.topK()) : null;
        if (vector != null) {
            outcome.record(vector, "VECTOR", target.knowledge().getId());
        }
        RouteResult keyword = target.keywordEnabled(mode)
                ? keywordRetrievalService.retrieve(authorized, query, target.topK()) : null;
        if (keyword != null) {
            outcome.record(keyword, "KEYWORD", target.knowledge().getId());
        }
        return new KnowledgeRoutes(vector, keyword);
    }

    private AuthorizedKnowledge authorize(AiKnowledgeDO knowledge, LoginUser loginUser, RetrievalOutcome outcome) {
        try {
            return knowledgePermissionService.authorize(knowledge, loginUser);
        } catch (KnowledgeFilterDeniedException ex) {
            // 业务否定（不存在/未绑定/无部门/版本未索引完成）：短路，零引擎调用
            outcome.recordExcluded(RetrievalOutcome.STAGE_PERMISSION, knowledge.getId(), ex.getReasonCode());
            return null;
        } catch (RuntimeException ex) {
            Classification classification = AbstractRetrievalService.classifyPermissionFailure(ex);
            if (classification == null) {
                throw ex; // 不变量 / 配置 / 未知异常：不落否定码
            }
            outcome.recordPermissionFailure(classification, knowledge.getId(), ex.toString());
            return null;
        }
    }
}
