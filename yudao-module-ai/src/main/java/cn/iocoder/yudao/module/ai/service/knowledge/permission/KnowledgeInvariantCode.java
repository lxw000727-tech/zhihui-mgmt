package cn.iocoder.yudao.module.ai.service.knowledge.permission;

/**
 * 不变量码命名空间（INVARIANT）：数据或配置自相矛盾，既不是“不允许”，也不是基础设施故障。
 * 与 {@link KnowledgeDenyCode} 互不复用——多结果、影响行数异常不得并入普通否定码。
 */
public enum KnowledgeInvariantCode {

    /** 数据不一致：主键多行、UPDATE 影响行数 ≠ 1、租户过滤被破坏、部门范围悬空 */
    DATA_INCONSISTENT("数据不一致：主键查出多行、UPDATE 影响行数 ≠ 1、行内租户与查询条件不符、"
            + "mode=CUSTOM 却无部门行、部门行引用不存在/他租户/停用部门", "ERROR"),

    /** 并发修改：UPDATE 带改前 perm_version 仍影响 0 行，说明期间被他人改过——拒绝而不是覆盖 */
    CONCURRENT_MODIFICATION("并发修改：带改前 perm_version 的条件更新影响 0 行，期间已被其它事务修改", "ERROR"),

    /** 配置或入参不合法：dept_scope_mode 为空或非法、perm_version 缺失、变更入参 mode/部门非法 */
    CONFIG_INVALID("配置或入参不合法：dept_scope_mode 为空或非法、perm_version/indexed_perm_version 缺失、"
            + "变更入参 mode 或部门非法", "ERROR");

    private final String trigger;
    private final String logLevel;

    KnowledgeInvariantCode(String trigger, String logLevel) {
        this.trigger = trigger;
        this.logLevel = logLevel;
    }

    public String code() {
        return name();
    }

    public String trigger() {
        return trigger;
    }

    public String logLevel() {
        return logLevel;
    }
}
