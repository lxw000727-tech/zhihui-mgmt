package cn.iocoder.yudao.module.ai.service.knowledge.permission;

/**
 * 业务否定（DENY）：每个实例带一个 {@link KnowledgeDenyCode}，内部可分辨，对外统一表现为“库不可见”。
 *
 * <p>{@link #getInternalReason()} 只用于安全审计日志与指标（跨租户探测 vs 真不存在分开计数），
 * 不进 OpenAPI 枚举、不回显给调用方。
 */
public class KnowledgeFilterDeniedException extends RuntimeException {

    // 已定码值：字符串保持原样，不得改名（日志/告警按此检索）
    public static final String NOT_FOUND = KnowledgeDenyCode.KB_NOT_FOUND.code();
    public static final String TENANT_MISMATCH = KnowledgeDenyCode.TENANT_MISMATCH.code();
    public static final String ROLE_UNBOUND = KnowledgeDenyCode.ROLE_UNBOUND.code();
    public static final String NO_DEPT = KnowledgeDenyCode.NO_DEPT.code();
    public static final String DEPT_NOT_IN_SCOPE = KnowledgeDenyCode.DEPT_NOT_IN_SCOPE.code();

    private final KnowledgeDenyCode denyCode;
    private final KnowledgeDenyInternalReason internalReason;

    /** 单参构造约定为“无登录上下文” */
    public KnowledgeFilterDeniedException(String message) {
        this(KnowledgeDenyCode.NO_LOGIN_CONTEXT, message);
    }

    public KnowledgeFilterDeniedException(String reasonCode, String message) {
        this(KnowledgeDenyCode.valueOf(reasonCode), message);
    }

    public KnowledgeFilterDeniedException(KnowledgeDenyCode denyCode, String message) {
        this(denyCode, defaultInternalReason(denyCode), message);
    }

    public KnowledgeFilterDeniedException(KnowledgeDenyCode denyCode, KnowledgeDenyInternalReason internalReason,
                                          String message) {
        super(message);
        this.denyCode = denyCode;
        this.internalReason = internalReason == null ? defaultInternalReason(denyCode) : internalReason;
    }

    public String getReasonCode() {
        return denyCode.code();
    }

    public KnowledgeDenyCode getDenyCode() {
        return denyCode;
    }

    public KnowledgeDenyInternalReason getInternalReason() {
        return internalReason;
    }

    /** 未显式给出内部原因时的保守映射（KB_NOT_FOUND 默认按真不存在，避免把探测误报为普通缺失） */
    private static KnowledgeDenyInternalReason defaultInternalReason(KnowledgeDenyCode code) {
        return switch (code) {
            case NO_LOGIN_CONTEXT -> KnowledgeDenyInternalReason.NO_LOGIN_CONTEXT;
            case NO_TENANT_CONTEXT -> KnowledgeDenyInternalReason.NO_TENANT_CONTEXT;
            case KB_NOT_FOUND -> KnowledgeDenyInternalReason.TRUE_NOT_FOUND;
            case TENANT_MISMATCH -> KnowledgeDenyInternalReason.ENTRY_TENANT_MISMATCH;
            case ROLE_UNBOUND -> KnowledgeDenyInternalReason.NO_ROLE_BINDING;
            case PERM_VERSION_MISMATCH -> KnowledgeDenyInternalReason.PERM_VERSION_NOT_INDEXED;
            case NO_DEPT -> KnowledgeDenyInternalReason.USER_NO_DEPT;
            case DEPT_NOT_IN_SCOPE -> KnowledgeDenyInternalReason.DEPT_OUT_OF_SCOPE;
        };
    }
}