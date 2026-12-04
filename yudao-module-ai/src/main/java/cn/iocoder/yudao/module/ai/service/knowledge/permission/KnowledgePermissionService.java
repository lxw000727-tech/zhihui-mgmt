package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 知识库权限公式（唯一实现）：
 * 允许 = 租户匹配 AND 角色绑定该库 AND（dept_scope_mode=ALL OR 用户部门与 ai_knowledge_dept 交集非空）。
 * 版本不一致整库跳过；所有读取实时查库，不做本地缓存。
 *
 * 三态：ALLOW（签发 {@link AuthorizedKnowledge}）/ DENY（{@link KnowledgeFilterDeniedException} +
 * {@link KnowledgeDenyCode}）/ ERROR（不变量 {@link KnowledgeFilterInvariantException}；DB 异常原样上抛，
 * 由检索层归 infra）。基础设施错误不得降级成业务否定；未知异常不归任何否定码。
 *
 * 读路径短路顺序：无登录上下文 → 无租户上下文 → KB 存在性（查询自带 tenant_id）→ 角色绑定 → 部门范围。
 */
@Slf4j
@Service
public class KnowledgePermissionService {

    @Resource
    private JdbcTemplate jdbcTemplate;
    @Resource
    private KnowledgeFilterBuilder filterBuilder;
    @Resource
    private KnowledgeSecurityMetrics securityMetrics;

    /**
     * 入口 1（读）：校验权限公式并产出检索凭证。否定码见 {@link KnowledgeDenyCode}，对外统一表现为“库不可见”。
     */
    public AuthorizedKnowledge authorize(AiKnowledgeDO knowledge, LoginUser loginUser) {
        return new AuthorizedKnowledge(knowledge, checkAndBuild(knowledge, loginUser));
    }

    public KnowledgeFilter checkAndBuild(AiKnowledgeDO knowledge, LoginUser loginUser) {
        // 短路 1：无登录上下文——独立否定码，零查库
        if (loginUser == null) {
            KnowledgeFilterDeniedException ex = new KnowledgeFilterDeniedException(
                    KnowledgeDenyCode.NO_LOGIN_CONTEXT, "未登录");
            securityMetrics.recordDeny(ex, null, null, knowledge == null ? null : knowledge.getId());
            throw ex;
        }
        // 短路 2：无租户上下文——独立否定码，零查库
        Long tenantId = loginUser.getTenantId();
        if (tenantId == null) {
            KnowledgeFilterDeniedException ex = new KnowledgeFilterDeniedException(
                    KnowledgeDenyCode.NO_TENANT_CONTEXT, "登录态缺少租户");
            securityMetrics.recordDeny(ex, loginUser.getId(), null, knowledge == null ? null : knowledge.getId());
            throw ex;
        }
        if (knowledge == null || knowledge.getId() == null) {
            throw new KnowledgeFilterConfigException("knowledge/id 不能为空");
        }
        // 短路 3：KB 存在性 + 安全字段现读——查询自带 tenant_id 条件；查不到即止，不进入角色绑定。
        // 权限判定所用的 dept_scope_mode / perm_version / indexed_perm_version 必须取库中现值，
        // 不得信任调用方传入 DO（DO 可能来自缓存、旧快照或被构造的请求参数）。
        List<KnowledgeSecuritySnapshot> rows = jdbcTemplate.query(
                "SELECT tenant_id, dept_scope_mode, perm_version, indexed_perm_version FROM ai_knowledge "
                        + "WHERE id = ? AND tenant_id = ? AND deleted = 0",
                (rs, rowNum) -> new KnowledgeSecuritySnapshot(
                        rs.getLong("tenant_id"),
                        rs.getString("dept_scope_mode"),
                        rs.getObject("perm_version") == null ? null : rs.getLong("perm_version"),
                        rs.getObject("indexed_perm_version") == null ? null : rs.getLong("indexed_perm_version")),
                knowledge.getId(), tenantId);
        if (rows.isEmpty()) {
            KnowledgeDenyInternalReason reason = classifyNotFound(knowledge.getId());
            throw deny(knowledge.getId(), loginUser.getId(), tenantId, KnowledgeDenyCode.KB_NOT_FOUND,
                    reason, "库在当前租户不存在");
        }
        KnowledgeSecuritySnapshot snapshot = rows.size() == 1
                ? validateSingleRow(rows.get(0), tenantId, knowledge.getId())
                : rejectMultipleRows(rows, tenantId, knowledge.getId());
        // 用库中现读值覆盖安全字段；其余字段（embedding 模型、topK、阈值）沿用调用方 DO
        AiKnowledgeDO effective = copyWithSecurityFields(knowledge, snapshot);
        // 短路 4：角色绑定
        if (!isRoleBound(loginUser, knowledge.getId())) {
            throw deny(knowledge.getId(), loginUser.getId(), tenantId, KnowledgeDenyCode.ROLE_UNBOUND,
                    "当前角色未绑定该知识库");
        }
        // 短路 5：部门范围（版本未索引完成 / 无部门 / 部门不在范围）
        Set<Long> depts = loadDeptScope(knowledge.getId(), tenantId);
        return filterBuilder.build(effective, tenantId, userDeptId(loginUser), depts);
    }

    /**
     * 审计主体（同源派生）：user_id 为结构化主口径，creator 供展示兼容。
     * 有登录态：user_id=登录用户 id，creator=昵称（缺省则 id 字符串）；
     * 无登录态（测试/定时任务直调）：user_id=0，creator 标明来源，绝不伪造真实用户。
     */
    record AuditActor(long userId, String creator, String traceId) {
    }

    private static AuditActor resolveAuditActor() {
        cn.iocoder.yudao.framework.security.core.LoginUser loginUser =
                cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUser();
        String traceId = cn.iocoder.yudao.module.ai.framework.audit.AuditTraceContext.current();
        if (loginUser == null || loginUser.getId() == null) {
            return new AuditActor(0L, "system:no-login-context", traceId);
        }
        String nickname = loginUser.getInfo() == null ? null
                : loginUser.getInfo().get(cn.iocoder.yudao.framework.security.core.LoginUser.INFO_KEY_NICKNAME);
        String creator = nickname == null || nickname.isBlank() ? String.valueOf(loginUser.getId()) : nickname;
        return new AuditActor(loginUser.getId(), creator, traceId);
    }

    /** 写路径读到的改动前状态（乐观锁基准） */
    record ScopeRow(String deptScopeMode, Long permVersion) {
    }

    /** 安全字段快照：只含授权判定需要的列 */
    record KnowledgeSecuritySnapshot(Long tenantId, String deptScopeMode, Long permVersion,
                                             Long indexedPermVersion) {
    }

    /** 单行校验：行内租户必须等于查询条件租户 */
    private static KnowledgeSecuritySnapshot validateSingleRow(KnowledgeSecuritySnapshot row, Long tenantId,
                                                               Long knowledgeId) {
        if (!tenantId.equals(row.tenantId())) {
            log.error("[checkAndBuild][DATA_INCONSISTENT] knowledge={} 行内租户 {} 与查询条件租户 {} 不符",
                    knowledgeId, row.tenantId(), tenantId);
            throw new KnowledgeFilterInvariantException(KnowledgeInvariantCode.DATA_INCONSISTENT,
                    "库记录租户与查询条件不符 knowledgeId=" + knowledgeId);
        }
        return row;
    }

    /**
     * 多行：数据被破坏。逐行校验租户（与行序无关，首行他租户同样拒），然后按重复拒绝。
     */
    private static KnowledgeSecuritySnapshot rejectMultipleRows(List<KnowledgeSecuritySnapshot> rows, Long tenantId,
                                                                Long knowledgeId) {
        for (KnowledgeSecuritySnapshot row : rows) {
            validateSingleRow(row, tenantId, knowledgeId);
        }
        log.error("[checkAndBuild][DATA_INCONSISTENT] knowledge={} 主键查出多行 rows={}", knowledgeId, rows.size());
        throw new KnowledgeFilterInvariantException(KnowledgeInvariantCode.DATA_INCONSISTENT,
                "知识库记录重复 knowledgeId=" + knowledgeId);
    }

    /** 只覆盖安全字段，避免把调用方的旧快照带入授权判定 */
    private static AiKnowledgeDO copyWithSecurityFields(AiKnowledgeDO source, KnowledgeSecuritySnapshot snapshot) {
        AiKnowledgeDO effective = new AiKnowledgeDO().setId(source.getId());
        effective.setName(source.getName());
        effective.setEmbeddingModelId(source.getEmbeddingModelId());
        effective.setEmbeddingModel(source.getEmbeddingModel());
        effective.setTopK(source.getTopK());
        effective.setSimilarityThreshold(source.getSimilarityThreshold());
        effective.setDeptScopeMode(snapshot.deptScopeMode());
        effective.setPermVersion(snapshot.permVersion());
        effective.setIndexedPermVersion(snapshot.indexedPermVersion());
        return effective;
    }

    /**
     * 对外统一 KB_NOT_FOUND，内部再查一次（**不带** tenant_id）只为区分：
     * 行存在但属于其它租户 = 越权探测（TENANT_SCOPE_MISS，独立告警）；查不到 = 真不存在。
     * 该查询只在否定路径执行，正常放行路径零额外开销。
     */
    private KnowledgeDenyInternalReason classifyNotFound(Long knowledgeId) {
        // 纪律：输入先规范化（id<=0/null 直接判真不存在，不发查询）；只做 exists 探测——
        // `SELECT 1 ... WHERE id=? AND deleted=0 LIMIT 1`，主键等值、最多一行，因此**没有多行分支**；
        // 查到行=该 id 在其它租户存在（带 tenant_id 的授权查询才查不到）= 越权探测；
        // 查不到=真不存在。该查询不参与授权决策、不写缓存；自身异常不影响对外码（仍为 KB_NOT_FOUND）。
        if (knowledgeId == null || knowledgeId <= 0) {
            return KnowledgeDenyInternalReason.TRUE_NOT_FOUND;
        }
        try {
            List<Integer> exists = jdbcTemplate.queryForList(
                    "SELECT 1 FROM ai_knowledge WHERE id = ? AND deleted = 0 LIMIT 1", Integer.class, knowledgeId);
            return exists.isEmpty()
                    ? KnowledgeDenyInternalReason.TRUE_NOT_FOUND : KnowledgeDenyInternalReason.TENANT_SCOPE_MISS;
        } catch (RuntimeException ex) {
            log.warn("[classifyNotFound][分类查询失败，按原因未知记账] knowledge={} err={}", knowledgeId, ex.toString());
            return KnowledgeDenyInternalReason.CLASSIFICATION_FAILED;
        }
    }

    private KnowledgeFilterDeniedException deny(Long knowledgeId, Long userId, Long tenantId,
                                                KnowledgeDenyCode code, String message) {
        return deny(knowledgeId, userId, tenantId, code,
                code == KnowledgeDenyCode.KB_NOT_FOUND
                        ? KnowledgeDenyInternalReason.TRUE_NOT_FOUND : null, message);
    }

    private KnowledgeFilterDeniedException deny(Long knowledgeId, Long userId, Long tenantId, KnowledgeDenyCode code,
                                                KnowledgeDenyInternalReason internalReason, String message) {
        return deny(knowledgeId, userId, tenantId, code, internalReason, message,
                KnowledgeSecurityMetrics.QueryPhase.READ);
    }

    private KnowledgeFilterDeniedException deny(Long knowledgeId, Long userId, Long tenantId, KnowledgeDenyCode code,
                                                KnowledgeDenyInternalReason internalReason, String message,
                                                KnowledgeSecurityMetrics.QueryPhase phase) {
        KnowledgeFilterDeniedException ex = new KnowledgeFilterDeniedException(code, internalReason, message);
        securityMetrics.recordDeny(ex, userId, tenantId, knowledgeId, phase);
        return ex;
    }

    private boolean isRoleBound(LoginUser loginUser, Long knowledgeId) {
        if (isSuperAdmin(loginUser.getId())) {
            return true;
        }
        List<String> ids = jdbcTemplate.queryForList(
                "SELECT r.knowledge_ids FROM ai_chat_role r " +
                        "JOIN system_user_role ur ON ur.role_id = r.id AND ur.deleted = 0 " +
                        "WHERE ur.user_id = ? AND r.deleted = 0 AND r.status = 0",
                String.class, loginUser.getId());
        for (String raw : ids) {
            if (raw == null) {
                continue;
            }
            for (String part : raw.split(",")) {
                if (part.trim().equals(String.valueOf(knowledgeId))) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isSuperAdmin(Long userId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM system_user_role ur JOIN system_role r ON r.id = ur.role_id " +
                        "WHERE ur.user_id = ? AND ur.deleted = 0 AND r.deleted = 0 AND r.code = 'super_admin'",
                Integer.class, userId);
        return count != null && count > 0;
    }

    /** 仅经已校验租户的入口调用（checkAndBuild / updateDeptScope），不对外暴露。 */
    private Set<Long> loadDeptScope(Long knowledgeId, Long tenantId) {
        List<Long> depts = jdbcTemplate.queryForList(
                "SELECT dept_id FROM ai_knowledge_dept WHERE knowledge_id = ? AND tenant_id = ? AND deleted = 0",
                Long.class, knowledgeId, tenantId);
        Set<Long> result = new LinkedHashSet<>();
        for (Long deptId : depts) {
            if (deptId == null) {
                log.error("[loadDeptScope][DATA_INCONSISTENT] knowledge={} 部门行为空", knowledgeId);
                throw new KnowledgeFilterInvariantException(KnowledgeInvariantCode.DATA_INCONSISTENT,
                        "知识库部门行为空 knowledgeId=" + knowledgeId);
            }
            List<Long> valid = jdbcTemplate.queryForList(
                    "SELECT id FROM system_dept WHERE id = ? AND tenant_id = ? AND deleted = 0 AND status = 0",
                    Long.class, deptId, tenantId);
            if (valid.isEmpty()) {
                log.error("[loadDeptScope][DATA_INCONSISTENT] knowledge={} 部门行引用不存在/他租户/停用部门 dept={}",
                        knowledgeId, deptId);
                throw new KnowledgeFilterInvariantException(KnowledgeInvariantCode.DATA_INCONSISTENT,
                        "知识库部门行引用非法部门 knowledgeId=" + knowledgeId + " deptId=" + deptId);
            }
            result.add(deptId);
        }
        return result;
    }

    private Long userDeptId(LoginUser loginUser) {
        if (loginUser.getInfo() == null) {
            return null;
        }
        String value = loginUser.getInfo().get(LoginUser.INFO_KEY_DEPT_ID);
        try {
            return value == null ? null : Long.valueOf(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * 变更部门范围：只允许经本方法；值变更才 perm_version+1；与部门行更新、审计写入同一事务。
     *
     * 写路径短路顺序：无租户上下文（零查库）→ 入口错配（零查库）→ 入参/配置 → KB 存在性（查询自带 tenant_id）
     * → 部门合法性 → 值未变即止（零写入）→ 写入；UPDATE 影响行数 ≠ 1 或审计写失败则整笔回滚。
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateDeptScope(Long knowledgeId, Long tenantId, String mode, List<Long> deptIds, String operator) {
        // 短路 1：无租户上下文——零查库、零写入
        Long contextTenant = TenantContextHolder.getTenantId();
        if (contextTenant == null) {
            throw deny(knowledgeId, null, tenantId, KnowledgeDenyCode.NO_TENANT_CONTEXT,
                    KnowledgeDenyInternalReason.NO_TENANT_CONTEXT, "变更入口缺少租户上下文",
                    KnowledgeSecurityMetrics.QueryPhase.WRITE);
        }
        // 短路 2：入口错配——零查库、零写入
        if (tenantId == null || !contextTenant.equals(tenantId)) {
            throw deny(knowledgeId, null, contextTenant, KnowledgeDenyCode.TENANT_MISMATCH,
                    KnowledgeDenyInternalReason.ENTRY_TENANT_MISMATCH, "跨租户变更被拒绝",
                    KnowledgeSecurityMetrics.QueryPhase.WRITE);
        }
        if (knowledgeId == null) {
            throw new KnowledgeFilterConfigException("knowledgeId 不能为空");
        }
        if (!KnowledgeFilterBuilder.MODE_ALL.equals(mode) && !KnowledgeFilterBuilder.MODE_CUSTOM.equals(mode)) {
            throw new KnowledgeFilterConfigException("非法 mode=" + mode);
        }
        // 短路 3：KB 存在性 + 取改前 perm_version（乐观锁基准）——查询自带 tenant_id 条件
        List<ScopeRow> modeRows = jdbcTemplate.query(
                "SELECT dept_scope_mode, perm_version FROM ai_knowledge "
                        + "WHERE id = ? AND tenant_id = ? AND deleted = 0",
                (rs, rowNum) -> new ScopeRow(rs.getString("dept_scope_mode"),
                        rs.getObject("perm_version") == null ? null : rs.getLong("perm_version")),
                knowledgeId, tenantId);
        if (modeRows.isEmpty()) {
            throw deny(knowledgeId, null, tenantId, KnowledgeDenyCode.KB_NOT_FOUND,
                    classifyNotFound(knowledgeId), "知识库不存在", KnowledgeSecurityMetrics.QueryPhase.WRITE);
        }
        if (modeRows.size() != 1) {
            log.error("[updateDeptScope][DATA_INCONSISTENT] knowledge={} 主键查出多行 rows={}", knowledgeId, modeRows.size());
            throw new KnowledgeFilterInvariantException(KnowledgeInvariantCode.DATA_INCONSISTENT,
                    "知识库记录重复 knowledgeId=" + knowledgeId);
        }
        ScopeRow scopeRow = modeRows.get(0);
        String oldMode = String.valueOf(scopeRow.deptScopeMode());
        Long expectedPermVersion = scopeRow.permVersion();
        if (expectedPermVersion == null) {
            throw new KnowledgeFilterConfigException("perm_version 未配置 knowledgeId=" + knowledgeId);
        }
        List<Long> normalized = new ArrayList<>();
        if (KnowledgeFilterBuilder.MODE_CUSTOM.equals(mode)) {
            if (deptIds == null || deptIds.isEmpty()) {
                throw new KnowledgeFilterConfigException("CUSTOM 模式部门不能为空");
            }
            Set<Long> unique = new LinkedHashSet<>(deptIds);
            for (Long deptId : unique) {
                List<Long> valid = jdbcTemplate.queryForList(
                        "SELECT id FROM system_dept WHERE id = ? AND tenant_id = ? AND deleted = 0 AND status = 0",
                        Long.class, deptId, tenantId);
                if (valid.isEmpty()) {
                    throw new KnowledgeFilterConfigException("非法/跨租户部门 deptId=" + deptId);
                }
                normalized.add(deptId);
            }
        }
        List<Long> oldDepts = jdbcTemplate.queryForList(
                "SELECT dept_id FROM ai_knowledge_dept WHERE knowledge_id = ? AND tenant_id = ? AND deleted = 0",
                Long.class, knowledgeId, tenantId);
        boolean changed = !mode.equals(oldMode) || !new LinkedHashSet<>(oldDepts).equals(new LinkedHashSet<>(normalized));
        if (!changed) {
            log.info("[updateDeptScope][值未变，不递增版本] knowledge={} operator={}", knowledgeId, operator);
            return;
        }
        // 乐观锁：UPDATE 带改前 perm_version，命中 0 行说明并发变更，直接拒绝（不覆盖别人的修改）
        int updated = jdbcTemplate.update("UPDATE ai_knowledge SET dept_scope_mode = ?, "
                        + "perm_version = perm_version + 1, updater = ? "
                        + "WHERE id = ? AND tenant_id = ? AND perm_version = ?",
                mode, operator, knowledgeId, tenantId, expectedPermVersion);
        if (updated != 1) {
            // 0 行 = 期间被他人改过；>1 行 = 主键/唯一约束被破坏。两者都 fail-closed，不覆盖
            log.error("[updateDeptScope][CONCURRENT_OR_DUPLICATE] knowledge={} expectedPerm={} updated={}",
                    knowledgeId, expectedPermVersion, updated);
            throw new KnowledgeFilterInvariantException(KnowledgeInvariantCode.CONCURRENT_MODIFICATION,
                    "权限变更版本冲突（并发修改），请重读后重试 knowledgeId=" + knowledgeId
                            + " expectedPermVersion=" + expectedPermVersion + " updated=" + updated);
        }
        jdbcTemplate.update("DELETE FROM ai_knowledge_dept WHERE knowledge_id = ? AND tenant_id = ?",
                knowledgeId, tenantId);
        for (Long deptId : normalized) {
            jdbcTemplate.update("INSERT INTO ai_knowledge_dept (knowledge_id, dept_id, tenant_id, creator) "
                    + "VALUES (?, ?, ?, ?)", knowledgeId, deptId, tenantId, operator);
        }
        // 审计与版本递增同一事务：写失败必须阻断本次变更
        AuditActor actor = resolveAuditActor();
        jdbcTemplate.update("INSERT INTO system_operate_log " +
                        "(trace_id, user_id, user_type, type, sub_type, biz_id, action, success, extra, " +
                        "creator, tenant_id) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                // trace_id 列为 NOT NULL DEFAULT ''：取不到写空串（语义等同 NULL），绝不生成假值
                actor.traceId() == null ? "" : actor.traceId(),
                actor.userId(), 2, "AI_KB_PERM", "UPDATE_DEPT_SCOPE", knowledgeId,
                "mode:" + oldMode + "->" + mode,
                true, "depts:" + oldDepts + "->" + normalized, actor.creator(), tenantId);
        log.info("[updateDeptScope][AUDIT] knowledge={} actorUserId={} traceId={} creator={}",
                knowledgeId, actor.userId(), actor.traceId(), actor.creator());
        log.info("[updateDeptScope][AUDIT][权限变更] knowledge={} mode={} depts={} operator={} tenant={}",
                knowledgeId, mode, normalized, operator, tenantId);
    }
}
