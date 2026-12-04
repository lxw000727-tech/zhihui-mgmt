package cn.iocoder.yudao.module.ai.service.knowledge.permission;

/**
 * 业务否定（DENY）：每个实例带一个 {@link KnowledgeDenyCode}，内部可分辨，对外统一表现为“库不可见”。
 */
public class KnowledgeFilterDeniedException extends RuntimeException {

    // 已定码值：字符串保持原样，不得改名（日志/告警按此检索）
    public static final String NOT_FOUND = KnowledgeDenyCode.KB_NOT_FOUND.code();
    public static final String TENANT_MISMATCH = KnowledgeDenyCode.TENANT_MISMATCH.code();
    public static final String ROLE_UNBOUND = KnowledgeDenyCode.ROLE_UNBOUND.code();
    public static final String NO_DEPT = KnowledgeDenyCode.NO_DEPT.code();
    public static final String DEPT_NOT_IN_SCOPE = KnowledgeDenyCode.DEPT_NOT_IN_SCOPE.code();

    private final KnowledgeDenyCode denyCode;

    /** 单参构造约定为“无登录上下文” */
    public KnowledgeFilterDeniedException(String message) {
        this(KnowledgeDenyCode.NO_LOGIN_CONTEXT, message);
    }

    public KnowledgeFilterDeniedException(String reasonCode, String message) {
        this(KnowledgeDenyCode.valueOf(reasonCode), message);
    }

    public KnowledgeFilterDeniedException(KnowledgeDenyCode denyCode, String message) {
        super(message);
        this.denyCode = denyCode;
    }

    public String getReasonCode() {
        return denyCode.code();
    }

    public KnowledgeDenyCode getDenyCode() {
        return denyCode;
    }
}
