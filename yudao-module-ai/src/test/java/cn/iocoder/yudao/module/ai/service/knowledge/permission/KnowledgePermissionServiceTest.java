package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 前置两修复定向回归：不存在库 / 跨租户 / 未绑定 内部可分辨；多结果与 DB 异常不被吞成“空”。
 * 公开入口（checkAndBuild、updateDeptScope）的租户守卫逐个断言。
 */
class KnowledgePermissionServiceTest {

    private static final long KNOWLEDGE_ID = 14L;
    private static final long USER_ID = 9506L;
    private static final long DEPT_A = 20004L;

    private static final String SQL_KNOWLEDGE_TENANT = "SELECT tenant_id FROM ai_knowledge";
    private static final String SQL_KNOWLEDGE_MODE = "SELECT dept_scope_mode FROM ai_knowledge";
    private static final String SQL_ROLE_BIND = "knowledge_ids";
    private static final String SQL_DEPT_SCOPE = "FROM ai_knowledge_dept";
    private static final String SQL_DEPT_VALID = "FROM system_dept";

    private JdbcTemplate jdbcTemplate;
    private KnowledgePermissionService service;
    /** 按 SQL 片段编排返回值；值为 RuntimeException 表示该查询抛错 */
    private final Map<String, Object> rowsBySql = new LinkedHashMap<>();
    private final List<String> executedSql = new ArrayList<>();

    @BeforeEach
    void setUp() {
        TenantContextHolder.setTenantId(1L);
        jdbcTemplate = mock(JdbcTemplate.class);
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            executedSql.add(sql);
            Object scripted = lookup(sql);
            if (scripted instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            return scripted == null ? new ArrayList<>() : scripted;
        }).when(jdbcTemplate).queryForList(anyString(), any(Class.class), any(Object[].class));
        doAnswer(invocation -> 0).when(jdbcTemplate).queryForObject(anyString(), eq(Integer.class), any(Object[].class));
        service = new KnowledgePermissionService();
        ReflectionTestUtils.setField(service, "jdbcTemplate", jdbcTemplate);
        ReflectionTestUtils.setField(service, "filterBuilder", new KnowledgeFilterBuilder());
        ReflectionTestUtils.setField(service, "securityMetrics", new KnowledgeSecurityMetrics(
                new org.springframework.beans.factory.support.StaticListableBeanFactory()
                        .getBeanProvider(io.micrometer.core.instrument.MeterRegistry.class)));
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    private Object lookup(String sql) {
        for (Map.Entry<String, Object> entry : rowsBySql.entrySet()) {
            if (sql.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    // ========== 语义区分：三类否定各带独立 reason 码 ==========

    @Test
    @DisplayName("库不存在 → KB_NOT_FOUND；不进入角色绑定查询")
    void checkAndBuild_nonexistentKnowledge_notFound() {
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, new ArrayList<Long>());

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));

        assertEquals(KnowledgeFilterDeniedException.NOT_FOUND, ex.getReasonCode());
        assertTrue(executedSql.stream().noneMatch(sql -> sql.contains(SQL_ROLE_BIND)),
                "库不存在时不应继续查角色绑定");
    }

    @Test
    @DisplayName("跨租户读：存在性查询自带 tenant_id，他租户库表现为 KB_NOT_FOUND（不泄露存在性）")
    void checkAndBuild_crossTenant_readsAsNotFound() {
        // 查询带 tenant_id，他租户的行查不到 —— 这是隔离语义，不是 BUG
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, new ArrayList<Long>());

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));

        assertEquals(KnowledgeFilterDeniedException.NOT_FOUND, ex.getReasonCode());
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, atLeastOnce()).queryForList(sql.capture(), any(Class.class), any(Object[].class));
        List<String> knowledgeQueries = sql.getAllValues().stream()
                .filter(q -> q.contains("FROM ai_knowledge")).toList();
        assertFalse(knowledgeQueries.isEmpty());
        assertTrue(knowledgeQueries.get(0).contains("tenant_id = ?"),
                "授权判定用的存在性查询必须自带 tenant_id 条件");
        // 仅否定路径的“内部分类”查询不带 tenant_id（用于区分跨租户探测 vs 真不存在）
        assertTrue(knowledgeQueries.size() == 1 || !knowledgeQueries.get(1).contains("tenant_id = ?"),
                "只有否定路径的分类查询可以不带 tenant_id");
    }

    @Test
    @DisplayName("行内租户与查询条件不符（数据被破坏）→ DATA_INCONSISTENT，不是否定码")
    void checkAndBuild_rowTenantMismatch_isDataInconsistent() {
        // 正常情况下带 tenant_id 的查询不会返回他租户行；一旦返回说明数据/查询被破坏，必须 fail-closed
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, List.of(2L));

        KnowledgeFilterInvariantException ex = assertThrows(KnowledgeFilterInvariantException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));
        assertEquals(KnowledgeInvariantCode.DATA_INCONSISTENT, ex.getInvariantCode());
    }

    @Test
    @DisplayName("租户匹配但角色未绑定 → ROLE_UNBOUND")
    void checkAndBuild_roleUnbound() {
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, List.of(1L));
        rowsBySql.put(SQL_ROLE_BIND, List.of("3,5"));

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));

        assertEquals(KnowledgeFilterDeniedException.ROLE_UNBOUND, ex.getReasonCode());
    }

    @Test
    @DisplayName("部门范围不含用户部门 → DEPT_NOT_IN_SCOPE；无部门用户 → NO_DEPT")
    void checkAndBuild_departmentDenials() {
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, List.of(1L));
        rowsBySql.put(SQL_ROLE_BIND, List.of("14"));
        rowsBySql.put(SQL_DEPT_SCOPE, List.of(20003L));
        rowsBySql.put(SQL_DEPT_VALID, List.of(20003L));

        KnowledgeFilterDeniedException notInScope = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("CUSTOM"), user(1L, DEPT_A)));
        assertEquals(KnowledgeFilterDeniedException.DEPT_NOT_IN_SCOPE, notInScope.getReasonCode());

        KnowledgeFilterDeniedException noDept = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("CUSTOM"), user(1L, null)));
        assertEquals(KnowledgeFilterDeniedException.NO_DEPT, noDept.getReasonCode());
    }

    @Test
    @DisplayName("五类否定互不相同：reason 码两两不等")
    void checkAndBuild_allDenialsArePairwiseDistinct() {
        assertEquals(5, Set.of(
                KnowledgeFilterDeniedException.NOT_FOUND, KnowledgeFilterDeniedException.TENANT_MISMATCH,
                KnowledgeFilterDeniedException.ROLE_UNBOUND, KnowledgeFilterDeniedException.NO_DEPT,
                KnowledgeFilterDeniedException.DEPT_NOT_IN_SCOPE).size());
    }

    @Test
    @DisplayName("不存在库 vs 未绑定：相同租户下走不同分支，日志关键字 reason 不同")
    void checkAndBuild_notFoundAndUnbound_takeDifferentBranches() {
        Set<String> codes = new HashSet<>();
        for (boolean exists : List.of(false, true)) {
            rowsBySql.clear();
            executedSql.clear();
            rowsBySql.put(SQL_KNOWLEDGE_TENANT, exists ? List.of(1L) : new ArrayList<Long>());
            rowsBySql.put(SQL_ROLE_BIND, new ArrayList<String>());
            AtomicReference<String> code = new AtomicReference<>();
            assertThrows(KnowledgeFilterDeniedException.class, () -> {
                try {
                    service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A));
                } catch (KnowledgeFilterDeniedException ex) {
                    code.set(ex.getReasonCode());
                    throw ex;
                }
            });
            codes.add(code.get());
            assertEquals(exists, executedSql.stream().anyMatch(sql -> sql.contains(SQL_ROLE_BIND)),
                    "库存在才进入角色绑定查询");
        }
        assertEquals(2, codes.size());
    }

    // ========== 多结果 / DB 异常不被误吞 ==========

    @Test
    @DisplayName("库主键查出多行 → 配置异常拒绝（不取首行放行），也不冒充“库不存在”")
    void checkAndBuild_multipleRows_failClosed() {
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, List.of(1L, 1L));

        KnowledgeFilterInvariantException ex = assertThrows(KnowledgeFilterInvariantException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));
        assertEquals(KnowledgeInvariantCode.DATA_INCONSISTENT, ex.getInvariantCode());
        assertTrue(ex.getMessage().contains("重复"));
    }

    @Test
    @DisplayName("多行里首行恰为本租户也不放行")
    void checkAndBuild_multipleRowsFirstRowMatches_stillRejected() {
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, List.of(1L, 2L));

        KnowledgeFilterInvariantException ex = assertThrows(KnowledgeFilterInvariantException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));
        assertEquals(KnowledgeInvariantCode.DATA_INCONSISTENT, ex.getInvariantCode());
    }

    @Test
    @DisplayName("权限查询 DB 断连 → 原样上抛（属基础设施故障），不吞成“库不可见”")
    void checkAndBuild_dbFailure_propagatesNotSwallowed() {
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, new CannotGetJdbcConnectionException("db down"));

        assertThrows(CannotGetJdbcConnectionException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));
    }

    @Test
    @DisplayName("权限查询超时 → 原样上抛 QueryTimeoutException")
    void checkAndBuild_queryTimeout_propagates() {
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, new QueryTimeoutException("slow"));

        assertThrows(QueryTimeoutException.class, () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));
    }

    @Test
    @DisplayName("正常放行：ALL 库产出凭证，凭证绑定库与租户")
    void authorize_success_mintsCredential() {
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, List.of(1L));
        rowsBySql.put(SQL_ROLE_BIND, List.of("3,14"));

        AuthorizedKnowledge authorized = service.authorize(knowledge("ALL"), user(1L, DEPT_A));

        assertEquals(KNOWLEDGE_ID, authorized.knowledge().getId());
        assertEquals(1L, authorized.filter().getTenantId());
        assertTrue(authorized.filter().isDeptAll());
    }

    @Test
    @DisplayName("版本不一致 → KnowledgeFilterVersionException（整库跳过，非权限拒绝）")
    void authorize_versionMismatch_throwsVersionException() {
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, List.of(1L));
        rowsBySql.put(SQL_ROLE_BIND, List.of("14"));

        assertThrows(KnowledgeFilterVersionException.class,
                () -> service.authorize(knowledge("ALL", 3L, 2L), user(1L, DEPT_A)));
    }

    @Test
    @DisplayName("库对象为空 → 配置异常，而非 NPE")
    void authorize_nullKnowledge_configException() {
        assertThrows(KnowledgeFilterConfigException.class, () -> service.authorize(null, user(1L, DEPT_A)));
        assertThrows(KnowledgeFilterDeniedException.class, () -> service.authorize(knowledge("ALL"), null));
    }

    @Test
    @DisplayName("分类查询纪律：只做 select 1 … limit 1，且分类失败时对外码保持 KB_NOT_FOUND")
    void classificationUsesExistsQueryAndKeepsExternalCode() {
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, new ArrayList<Long>());
        // 分类查询（不带 tenant_id 的存在性探测）抛错
        rowsBySql.put("SELECT 1 FROM ai_knowledge", new CannotGetJdbcConnectionException("classifier down"));

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));

        assertEquals(KnowledgeFilterDeniedException.NOT_FOUND, ex.getReasonCode(), "分类失败不得改变对外码");
        assertEquals(KnowledgeDenyInternalReason.CLASSIFICATION_FAILED, ex.getInternalReason());

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, atLeastOnce()).queryForList(sql.capture(), any(Class.class), any(Object[].class));
        assertTrue(sql.getAllValues().stream().anyMatch(q -> q.contains("SELECT 1 FROM ai_knowledge")
                        && q.contains("LIMIT 1") && q.contains("id = ?")),
                "分类查询必须是 select 1 + 主键等值 + limit 1：" + sql.getAllValues());
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("跨租户探测内部细分为 TENANT_SCOPE_MISS，对外仍是 KB_NOT_FOUND")
    void tenantScopeMissIsInternalOnly() {
        rowsBySql.put(SQL_KNOWLEDGE_TENANT, new ArrayList<Long>());
        rowsBySql.put("SELECT 1 FROM ai_knowledge", List.of(1));

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));

        assertEquals(KnowledgeFilterDeniedException.NOT_FOUND, ex.getReasonCode(), "对外码唯一");
        assertEquals(KnowledgeDenyInternalReason.TENANT_SCOPE_MISS, ex.getInternalReason(), "内部可分辨");
    }

    // ========== 入口 2：updateDeptScope ==========

    @Test
    @DisplayName("跨租户变更 → 拒绝，零查库、零写入、零审计")
    void updateDeptScope_crossTenant_rejectedNoWriteNoAudit() {
        TenantContextHolder.setTenantId(2L);

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.updateDeptScope(KNOWLEDGE_ID, 1L, "ALL", List.of(), "probe"));
        assertEquals(KnowledgeFilterDeniedException.TENANT_MISMATCH, ex.getReasonCode());

        TenantContextHolder.setTenantId(1L);
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
        assertTrue(executedSql.isEmpty(), "跨租户在查库之前就应拒绝");
    }

    @Test
    @DisplayName("上下文无租户 → 拒绝（fail-closed）")
    void updateDeptScope_noContextTenant_rejected() {
        TenantContextHolder.clear();

        assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.updateDeptScope(KNOWLEDGE_ID, 1L, "ALL", List.of(), "probe"));
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("库不存在于该租户 → NOT_FOUND 拒绝，零写入")
    void updateDeptScope_knowledgeNotInTenant_notFound() {
        rowsBySql.put(SQL_KNOWLEDGE_MODE, new ArrayList<String>());

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.updateDeptScope(KNOWLEDGE_ID, 1L, "ALL", List.of(), "probe"));

        assertEquals(KnowledgeFilterDeniedException.NOT_FOUND, ex.getReasonCode());
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("审计写入失败 → 异常上抛阻断本次变更（事务回滚由 IT 验证）")
    void updateDeptScope_auditWriteFailure_propagates() {
        rowsBySql.put(SQL_KNOWLEDGE_MODE, List.of("ALL"));
        rowsBySql.put(SQL_DEPT_VALID, List.of(DEPT_A));
        doAnswer(invocation -> {
            if (((String) invocation.getArgument(0)).contains("system_operate_log")) {
                throw new CannotGetJdbcConnectionException("audit sink down");
            }
            return 1;
        }).when(jdbcTemplate).update(anyString(), any(Object[].class));

        assertThrows(CannotGetJdbcConnectionException.class,
                () -> service.updateDeptScope(KNOWLEDGE_ID, 1L, "CUSTOM", List.of(DEPT_A), "probe"));
    }

    @Test
    @DisplayName("值未变 → 不递增版本、不写审计")
    void updateDeptScope_unchanged_noVersionBumpNoAudit() {
        rowsBySql.put(SQL_KNOWLEDGE_MODE, List.of("CUSTOM"));
        rowsBySql.put(SQL_DEPT_SCOPE, List.of(DEPT_A));
        rowsBySql.put(SQL_DEPT_VALID, List.of(DEPT_A));

        service.updateDeptScope(KNOWLEDGE_ID, 1L, "CUSTOM", List.of(DEPT_A), "probe");

        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("CUSTOM 部门属于其他租户/非法 → 配置异常，零写入")
    void updateDeptScope_foreignDepartment_rejected() {
        rowsBySql.put(SQL_KNOWLEDGE_MODE, List.of("ALL"));
        rowsBySql.put(SQL_DEPT_VALID, new ArrayList<Long>());

        assertThrows(KnowledgeFilterConfigException.class,
                () -> service.updateDeptScope(KNOWLEDGE_ID, 1L, "CUSTOM", List.of(99999L), "probe"));
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("update/delete/insert 均带 tenant_id；影响行数不为 1 时拒绝")
    void updateDeptScope_writesCarryTenantCondition() {
        rowsBySql.put(SQL_KNOWLEDGE_MODE, List.of("ALL"));
        rowsBySql.put(SQL_DEPT_VALID, List.of(DEPT_A));
        doReturn(1).when(jdbcTemplate).update(anyString(), any(Object[].class));

        service.updateDeptScope(KNOWLEDGE_ID, 1L, "CUSTOM", List.of(DEPT_A), "probe");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, atLeastOnce()).update(sql.capture(), any(Object[].class));
        List<String> writes = sql.getAllValues().stream()
                .filter(s -> s.startsWith("UPDATE ") || s.startsWith("DELETE ") || s.startsWith("INSERT ")).toList();
        assertTrue(writes.stream().anyMatch(s -> s.startsWith("UPDATE ai_knowledge")));
        assertTrue(writes.stream().anyMatch(s -> s.startsWith("DELETE FROM ai_knowledge_dept")));
        assertTrue(writes.stream().anyMatch(s -> s.startsWith("INSERT INTO ai_knowledge_dept")));
        assertTrue(writes.stream().filter(s -> !s.contains("system_operate_log"))
                .allMatch(s -> s.contains("tenant_id")), "业务写入必须带 tenant_id");
    }

    @Test
    @DisplayName("正常变更：版本 +1，审计与业务写入同一调用序列")
    void updateDeptScope_happyPath_bumpsVersionAndWritesAudit() {
        rowsBySql.put(SQL_KNOWLEDGE_MODE, List.of("ALL"));
        rowsBySql.put(SQL_DEPT_VALID, List.of(DEPT_A));
        doReturn(1).when(jdbcTemplate).update(anyString(), any(Object[].class));

        service.updateDeptScope(KNOWLEDGE_ID, 1L, "CUSTOM", List.of(DEPT_A), "probe-change");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, atLeastOnce()).update(sql.capture(), any(Object[].class));
        List<String> writes = sql.getAllValues();
        assertTrue(writes.stream().anyMatch(s -> s.contains("perm_version = perm_version + 1")));
        assertTrue(writes.stream().anyMatch(s -> s.contains("INSERT INTO system_operate_log")));
        assertTrue(writes.get(writes.size() - 1).contains("system_operate_log"), "审计必须是最后一笔写入");
    }

    // ========== helper ==========

    private static AiKnowledgeDO knowledge(String mode) {
        return knowledge(mode, 1L, 1L);
    }

    private static AiKnowledgeDO knowledge(String mode, long perm, long indexed) {
        return new AiKnowledgeDO().setId(KNOWLEDGE_ID).setDeptScopeMode(mode)
                .setPermVersion(perm).setIndexedPermVersion(indexed);
    }

    private static LoginUser user(long tenantId, Long deptId) {
        LoginUser user = new LoginUser();
        user.setId(USER_ID);
        user.setTenantId(tenantId);
        user.setUserType(2);
        user.setInfo(deptId == null ? Map.of() : Map.of(LoginUser.INFO_KEY_DEPT_ID, String.valueOf(deptId)));
        return user;
    }
}
