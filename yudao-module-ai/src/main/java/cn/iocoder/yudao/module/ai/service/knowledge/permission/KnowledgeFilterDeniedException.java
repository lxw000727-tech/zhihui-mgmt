package cn.iocoder.yudao.module.ai.service.knowledge.permission;

public class KnowledgeFilterDeniedException extends RuntimeException {
    public static final String NOT_FOUND = "KB_NOT_FOUND";
    public static final String TENANT_MISMATCH = "TENANT_MISMATCH";
    public static final String ROLE_UNBOUND = "ROLE_UNBOUND";
    public static final String NO_DEPT = "NO_DEPT";
    public static final String DEPT_NOT_IN_SCOPE = "DEPT_NOT_IN_SCOPE";

    private final String reasonCode;

    public KnowledgeFilterDeniedException(String message) {
        this(null, message);
    }

    public KnowledgeFilterDeniedException(String reasonCode, String message) {
        super(message);
        this.reasonCode = reasonCode;
    }

    public String getReasonCode() {
        return reasonCode;
    }
}
