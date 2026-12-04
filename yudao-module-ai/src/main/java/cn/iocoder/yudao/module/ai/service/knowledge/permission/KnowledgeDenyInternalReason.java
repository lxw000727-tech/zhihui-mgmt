package cn.iocoder.yudao.module.ai.service.knowledge.permission;

/**
 * 否定码的**内部细分原因**：只进安全审计日志与指标，**不进** OpenAPI 枚举、不新增对外码。
 *
 * <p>用途：跨租户探测与真不存在必须分开计数——否则安全告警会被普通“库不存在”淹没。
 * 对外的表现完全一致（读路径一律空数组；写路径一律 403 通用码）。
 */
public enum KnowledgeDenyInternalReason {

    /** 无登录上下文 */
    NO_LOGIN_CONTEXT("no_login_context"),
    /** 无租户上下文 */
    NO_TENANT_CONTEXT("no_tenant_context"),
    /** 库确实不存在（按 id 全表也查不到） */
    TRUE_NOT_FOUND("true_not_found"),
    /**
     * 库存在但属于其它租户：带 tenant_id 的查询查不到它。
     * 这是**越权探测**信号，必须与真不存在分开计数并独立告警。
     */
    TENANT_SCOPE_MISS("tenant_scope_miss"),
    /** 写入口：上下文租户与入参租户不一致 */
    ENTRY_TENANT_MISMATCH("entry_tenant_mismatch"),
    /** 角色未绑定 */
    NO_ROLE_BINDING("no_role_binding"),
    /** 权限变更未索引完成 */
    PERM_VERSION_NOT_INDEXED("perm_version_not_indexed"),
    /** 用户无部门 */
    USER_NO_DEPT("user_no_dept"),
    /** 用户部门不在库范围 */
    DEPT_OUT_OF_SCOPE("dept_out_of_scope"),
    /**
     * 分类查询自身失败：对外码保持稳定的 KB_NOT_FOUND，内部按“原因未知”记账，
     * 不因分类失败改变外部语义、不影响授权判定。
     */
    CLASSIFICATION_FAILED("classification_failed");

    private final String tag;

    KnowledgeDenyInternalReason(String tag) {
        this.tag = tag;
    }

    /** 指标标签值（小写下划线，低基数） */
    public String metricTag() {
        return tag;
    }
}