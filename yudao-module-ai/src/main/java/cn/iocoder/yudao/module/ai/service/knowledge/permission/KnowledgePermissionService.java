package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import cn.iocoder.yudao.framework.security.core.LoginUser;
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
 */
@Slf4j
@Service
public class KnowledgePermissionService {

    @Resource
    private JdbcTemplate jdbcTemplate;
    @Resource
    private KnowledgeFilterBuilder filterBuilder;

    /**
     * 入口 1（读）：校验权限公式并产出检索凭证。库不存在、跨租户、未绑定、无部门分别带不同 reasonCode，
     * 日志可分辨；对外统一表现为“库不可见”。查询出错（多行、DB 异常）不会被吞成“空”或“拒绝”。
     */
    public AuthorizedKnowledge authorize(AiKnowledgeDO knowledge, LoginUser loginUser) {
        return new AuthorizedKnowledge(knowledge, checkAndBuild(knowledge, loginUser));
    }

    public KnowledgeFilter checkAndBuild(AiKnowledgeDO knowledge, LoginUser loginUser) {
        if (loginUser == null) {
            throw new KnowledgeFilterDeniedException("未登录");
        }
        if (knowledge == null || knowledge.getId() == null) {
            throw new KnowledgeFilterConfigException("knowledge/id 不能为空");
        }
        Long tenantId = loginUser.getTenantId();
        List<Long> tenants = jdbcTemplate.queryForList(
                "SELECT tenant_id FROM ai_knowledge WHERE id = ? AND deleted = 0", Long.class, knowledge.getId());
        if (tenants.size() > 1) {
            // 主键查询只应有一行；多行说明数据被破坏，不能取“首行”碰运气放行
            log.error("[checkAndBuild][库记录多行，拒绝] knowledge={} rows={}", knowledge.getId(), tenants.size());
            throw new KnowledgeFilterConfigException("知识库记录重复 knowledgeId=" + knowledge.getId());
        }
        Long knowledgeTenant = tenants.isEmpty() ? null : tenants.get(0);
        if (knowledgeTenant == null) {
            log.warn("[checkAndBuild][库不可见] knowledge={} reason={}（库不存在）", knowledge.getId(),
                    KnowledgeFilterDeniedException.NOT_FOUND);
            throw new KnowledgeFilterDeniedException(KnowledgeFilterDeniedException.NOT_FOUND, "知识库不存在");
        }
        if (!knowledgeTenant.equals(tenantId)) {
            log.error("[checkAndBuild][库不可见] knowledge={} reason={} knowledgeTenant={} userTenant={}",
                    knowledge.getId(), KnowledgeFilterDeniedException.TENANT_MISMATCH, knowledgeTenant, tenantId);
            throw new KnowledgeFilterDeniedException(KnowledgeFilterDeniedException.TENANT_MISMATCH, "租户不匹配");
        }
        if (!isRoleBound(loginUser, knowledge.getId())) {
            throw new KnowledgeFilterDeniedException(KnowledgeFilterDeniedException.ROLE_UNBOUND, "当前角色未绑定该知识库");
        }
        Set<Long> depts = loadDeptScope(knowledge.getId(), tenantId);
        Long userDept = userDeptId(loginUser);
        return filterBuilder.build(knowledge, tenantId, userDept, depts);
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
        if (depts.isEmpty()) {
            return new LinkedHashSet<>();
        }
        Set<Long> result = new LinkedHashSet<>();
        for (Long deptId : depts) {
            if (deptId == null) {
                log.error("[loadDeptScope][非法空部门] knowledge={}", knowledgeId);
                throw new KnowledgeFilterConfigException("知识库部门为空 knowledgeId=" + knowledgeId);
            }
            List<Long> valid = jdbcTemplate.queryForList(
                    "SELECT id FROM system_dept WHERE id = ? AND tenant_id = ? AND deleted = 0 AND status = 0",
                    Long.class, deptId, tenantId);
            if (valid.isEmpty()) {
                log.error("[loadDeptScope][非法/跨租户部门] knowledge={} dept={}", knowledgeId, deptId);
                throw new KnowledgeFilterConfigException("知识库部门非法或跨租户 deptId=" + deptId);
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
     * 变更部门范围：只允许经本方法；值变更才 perm_version+1；与部门行更新同事务。
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateDeptScope(Long knowledgeId, Long tenantId, String mode, List<Long> deptIds, String operator) {
        Long contextTenant = cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.getTenantId();
        if (contextTenant == null || !contextTenant.equals(tenantId)) {
            log.error("[updateDeptScope][跨租户拒绝] passedTenant={} contextTenant={} knowledge={}",
                    tenantId, contextTenant, knowledgeId);
            throw new KnowledgeFilterDeniedException(KnowledgeFilterDeniedException.TENANT_MISMATCH, "跨租户变更被拒绝");
        }
        if (!KnowledgeFilterBuilder.MODE_ALL.equals(mode) && !KnowledgeFilterBuilder.MODE_CUSTOM.equals(mode)) {
            throw new KnowledgeFilterConfigException("非法 mode=" + mode);
        }
        // 入口 2 的库守卫：查询自带 tenant_id；库不存在于该租户则显式拒绝，不依赖 EmptyResult 异常兜底
        List<String> modeRows = jdbcTemplate.queryForList(
                "SELECT dept_scope_mode FROM ai_knowledge WHERE id = ? AND tenant_id = ? AND deleted = 0",
                String.class, knowledgeId, tenantId);
        if (modeRows.size() != 1) {
            log.error("[updateDeptScope][库不存在于该租户或记录重复，拒绝] knowledge={} rows={} tenant={}",
                    knowledgeId, modeRows.size(), tenantId);
            throw new KnowledgeFilterDeniedException(KnowledgeFilterDeniedException.NOT_FOUND, "知识库不存在");
        }
        String oldMode = String.valueOf(modeRows.get(0));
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
        int updated = jdbcTemplate.update("UPDATE ai_knowledge SET dept_scope_mode = ?, perm_version = perm_version + 1, "
                + "updater = ? WHERE id = ? AND tenant_id = ?", mode, operator, knowledgeId, tenantId);
        if (updated != 1) {
            throw new KnowledgeFilterDeniedException(KnowledgeFilterDeniedException.NOT_FOUND, "知识库不存在");
        }
        jdbcTemplate.update("DELETE FROM ai_knowledge_dept WHERE knowledge_id = ? AND tenant_id = ?",
                knowledgeId, tenantId);
        for (Long deptId : normalized) {
            jdbcTemplate.update("INSERT INTO ai_knowledge_dept (knowledge_id, dept_id, tenant_id, creator) "
                    + "VALUES (?, ?, ?, ?)", knowledgeId, deptId, tenantId, operator);
        }
        // 审计与版本递增同一事务：写失败必须阻断本次变更
        jdbcTemplate.update("INSERT INTO system_operate_log " +
                        "(trace_id, user_id, user_type, type, sub_type, biz_id, action, success, extra, " +
                        "creator, tenant_id) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                "", 0L, 2, "AI_KB_PERM", "UPDATE_DEPT_SCOPE", knowledgeId,
                "mode:" + oldMode + "->" + mode,
                true, "depts:" + oldDepts + "->" + normalized, operator, tenantId);
        log.info("[updateDeptScope][AUDIT][权限变更] knowledge={} mode={} depts={} operator={} tenant={}",
                knowledgeId, mode, normalized, operator, tenantId);
    }
}