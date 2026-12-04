package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 统一 filter builder：先做 schema 校验，字段缺失直接报配置错误；禁止各引擎手拼条件。
 *
 * 短路顺序（部门范围一步内的子顺序）：mode 为空 → 配置不合法；版本缺失 → 配置不合法；
 * perm_version ≠ indexed_perm_version → {@link KnowledgeFilterVersionException}（整库跳过）；
 * mode=ALL → 放行；mode 非法 → 配置不合法；CUSTOM 却无部门行 → 数据不一致；
 * 用户无部门 / 部门不在范围 → 业务否定。
 */
@Component
public class KnowledgeFilterBuilder {

    public static final String MODE_ALL = "ALL";
    public static final String MODE_CUSTOM = "CUSTOM";

    /**
     * @param knowledge       知识库（必须含 tenantId 通过调用方传入）
     * @param tenantId        当前租户
     * @param userDeptId      当前用户部门（无部门为 null）
     * @param knowledgeDepts  知识库 CUSTOM 部门集合
     * @throws KnowledgeFilterConfigException             配置/schema 不合法
     * @throws KnowledgeFilterInvariantException          CUSTOM 却无部门行（数据不一致）
     * @throws KnowledgeFilterVersionException            权限版本未索引完成
     * @throws KnowledgeFilterDeniedException             用户无部门 / 部门不在范围
     */
    public KnowledgeFilter build(AiKnowledgeDO knowledge, Long tenantId, Long userDeptId,
                                 Set<Long> knowledgeDepts) {
        if (knowledge == null || knowledge.getId() == null) {
            throw new KnowledgeFilterConfigException("knowledge 不能为空");
        }
        if (tenantId == null) {
            throw new KnowledgeFilterConfigException("tenantId 不能为空");
        }
        String mode = knowledge.getDeptScopeMode();
        if (mode == null) {
            throw new KnowledgeFilterConfigException("dept_scope_mode 未配置 knowledgeId=" + knowledge.getId());
        }
        Long perm = knowledge.getPermVersion();
        Long indexed = knowledge.getIndexedPermVersion();
        if (perm == null || indexed == null) {
            throw new KnowledgeFilterConfigException("perm_version/indexed_perm_version 未配置 knowledgeId=" + knowledge.getId());
        }
        if (!perm.equals(indexed)) {
            throw new KnowledgeFilterVersionException("权限版本未索引完成 knowledgeId=" + knowledge.getId()
                    + " perm=" + perm + " indexed=" + indexed);
        }
        if (MODE_ALL.equalsIgnoreCase(mode)) {
            return new KnowledgeFilter(tenantId, knowledge.getId(), Collections.emptySet(), true, perm);
        }
        if (!MODE_CUSTOM.equalsIgnoreCase(mode)) {
            throw new KnowledgeFilterConfigException("非法 dept_scope_mode=" + mode);
        }
        if (knowledgeDepts == null || knowledgeDepts.isEmpty()) {
            // mode=CUSTOM 而 ai_knowledge_dept 无行：两张表自相矛盾，属不变量而非否定
            throw new KnowledgeFilterInvariantException(KnowledgeInvariantCode.DATA_INCONSISTENT,
                    "mode=CUSTOM 但无部门行 knowledgeId=" + knowledge.getId());
        }
        if (userDeptId == null) {
            throw new KnowledgeFilterDeniedException(KnowledgeFilterDeniedException.NO_DEPT, "无部门用户禁止访问 CUSTOM 库 knowledgeId=" + knowledge.getId());
        }
        Set<Long> copy = new HashSet<>(knowledgeDepts);
        if (!copy.contains(userDeptId)) {
            throw new KnowledgeFilterDeniedException(KnowledgeFilterDeniedException.DEPT_NOT_IN_SCOPE, "用户部门不在知识库范围 knowledgeId=" + knowledge.getId());
        }
        return new KnowledgeFilter(tenantId, knowledge.getId(), copy, false, perm);
    }
}
