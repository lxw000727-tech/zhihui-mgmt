package cn.iocoder.yudao.module.ai.service.knowledge.permission;

/** 配置不合法：{@link KnowledgeInvariantCode#CONFIG_INVALID}。保留原类名，调用方无需改动。 */
public class KnowledgeFilterConfigException extends KnowledgeFilterInvariantException {
    public KnowledgeFilterConfigException(String message) {
        super(KnowledgeInvariantCode.CONFIG_INVALID, message);
    }
}
