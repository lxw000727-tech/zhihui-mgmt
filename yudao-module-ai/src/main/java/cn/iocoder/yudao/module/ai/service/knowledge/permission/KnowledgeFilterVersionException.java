package cn.iocoder.yudao.module.ai.service.knowledge.permission;

/**
 * 权限版本未索引完成：属于业务否定 {@link KnowledgeDenyCode#PERM_VERSION_MISMATCH}（整库 fail-closed 跳过），
 * 不是 infra——不置 incomplete，重索引完成后自动恢复。保留原类名。
 */
public class KnowledgeFilterVersionException extends KnowledgeFilterDeniedException {
    public KnowledgeFilterVersionException(String message) {
        super(KnowledgeDenyCode.PERM_VERSION_MISMATCH, message);
    }
}
