package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;

/**
 * 已通过权限公式的检索凭证：只能由 {@link KnowledgePermissionService#authorize} 签发。
 *
 * 检索层只有拿到凭证才允许调用引擎，凭证里同时带库与翻译好的过滤条件，
 * 路由服务不再各自查库校验，也不会在线程池里丢失登录/租户上下文后漏校验。
 */
public record AuthorizedKnowledge(AiKnowledgeDO knowledge, KnowledgeFilter filter) {

    public AuthorizedKnowledge {
        if (knowledge == null || knowledge.getId() == null || filter == null) {
            throw new KnowledgeFilterConfigException("AuthorizedKnowledge 缺少 knowledge/filter");
        }
    }
}
