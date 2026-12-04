package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.Set;

/**
 * 统一检索过滤条件：由 KnowledgeFilterBuilder 产出，ES/Milvus/simple 只做翻译。
 */
@Data
@AllArgsConstructor
public class KnowledgeFilter {

    private Long tenantId;
    private Long knowledgeId;
    /** ALL 时为空集合；CUSTOM 时为部门集合 */
    private Set<Long> deptIds;
    private boolean deptAll;
    private Long permissionVersion;
}