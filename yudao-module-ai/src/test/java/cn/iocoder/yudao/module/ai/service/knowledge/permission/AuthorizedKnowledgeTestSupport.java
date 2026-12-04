package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;

/**
 * 测试专用：绕过权限服务直接签发凭证，供检索层单测构造“已授权”输入。生产代码只能经
 * {@link KnowledgePermissionService#authorize} 签发。
 */
public final class AuthorizedKnowledgeTestSupport {

    private AuthorizedKnowledgeTestSupport() {
    }

    public static AuthorizedKnowledge mint(Long knowledgeId, Long tenantId) {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(knowledgeId).setDeptScopeMode("ALL")
                .setPermVersion(1L).setIndexedPermVersion(1L);
        return new AuthorizedKnowledge(knowledge,
                new KnowledgeFilter(tenantId, knowledgeId, java.util.Collections.emptySet(), true, 1L));
    }

    public static AuthorizedKnowledge mint(AiKnowledgeDO knowledge, KnowledgeFilter filter) {
        return new AuthorizedKnowledge(knowledge, filter);
    }
}
