package cn.iocoder.yudao.module.ai.service.knowledge.permission;

/**
 * 否定码命名空间（DENY.reason_code）：业务层“不允许”，不是故障，也不是数据损坏。
 *
 * 短路顺序固定为：{@link #NO_LOGIN_CONTEXT} → {@link #NO_TENANT_CONTEXT} → KB 存在性
 * （{@link #KB_NOT_FOUND}）→ 角色绑定（{@link #ROLE_UNBOUND}）→ 部门范围
 * （{@link #PERM_VERSION_MISMATCH} / {@link #NO_DEPT} / {@link #DEPT_NOT_IN_SCOPE}）。
 * 每行的副作用预算与日志级别见 {@link #sideEffectBudget()} / {@link #logLevel()}，
 * 矩阵文档由这些元数据生成，禁止只改文档不改码表。
 */
public enum KnowledgeDenyCode {

    /** 无登录用户（读路径第一步） */
    NO_LOGIN_CONTEXT("无登录用户", "WARN", "零查库、零写入、零引擎调用"),

    /** 登录态或变更入口拿不到租户 */
    NO_TENANT_CONTEXT("登录态缺少租户，或变更入口的租户上下文为空", "WARN", "零查库、零写入"),

    /** 库在当前租户不存在；读路径命中即短路，不再查角色绑定 */
    KB_NOT_FOUND("库在当前租户不存在（存在性查询自带 tenant_id 条件），读路径命中即短路；"
            + "对外统一 KB_NOT_FOUND，内部按是否他租户行细分 TENANT_SCOPE_MISS / TRUE_NOT_FOUND", "WARN",
            "读：放行路径 1 次；否定路径 2 次（第 2 次不带 tenant_id，仅用于内部分类）；写：1 次后拒绝；零写入"),

    /** 变更入口的上下文租户与入参租户不一致（入口错配） */
    TENANT_MISMATCH("变更入口：上下文租户 ≠ 入参 tenantId", "ERROR", "零查库、零写入、零审计"),

    /** 当前用户的角色未绑定该库（super_admin 跳过此步） */
    ROLE_UNBOUND("当前用户的角色未绑定该库（super_admin 跳过此步）", "WARN",
            "读：至多 3 次查询（存在性 1 + super_admin 计数 1 + 绑定 1）；零写入"),

    /** 权限变更尚未索引完成：perm_version ≠ indexed_perm_version，整库 fail-closed 跳过 */
    PERM_VERSION_MISMATCH("perm_version ≠ indexed_perm_version，权限变更尚未索引完成，整库 fail-closed 跳过；重索引完成后自动恢复",
            "WARN", "读：至多 3 + N 次查询（N 为库部门行数）；零写入"),

    /** CUSTOM 库要求用户有部门 */
    NO_DEPT("CUSTOM 库要求用户有部门，当前用户无部门", "WARN", "读：至多 3 + N 次查询；零写入"),

    /** CUSTOM 库：用户部门不在库部门范围内 */
    DEPT_NOT_IN_SCOPE("CUSTOM 库：用户部门不在库部门范围内", "WARN", "读：至多 3 + N 次查询；零写入");

    private final String trigger;
    private final String logLevel;
    private final String sideEffectBudget;

    KnowledgeDenyCode(String trigger, String logLevel, String sideEffectBudget) {
        this.trigger = trigger;
        this.logLevel = logLevel;
        this.sideEffectBudget = sideEffectBudget;
    }

    /** 对外/日志使用的稳定码值；等于枚举名，已定码值不得改名 */
    public String code() {
        return name();
    }

    public String trigger() {
        return trigger;
    }

    public String logLevel() {
        return logLevel;
    }

    public String sideEffectBudget() {
        return sideEffectBudget;
    }
}
