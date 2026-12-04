package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 统一 filter builder：先做 schema 校验，字段缺失直接报配置错误；禁止各引擎手拼条件。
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
     * @throws KnowledgeFilterConfigException 配置/版本/schema 不合法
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
            throw new KnowledgeFilterConfigException("CUSTOM 模式部门为空 knowledgeId=" + knowledge.getId());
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