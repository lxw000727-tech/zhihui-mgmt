package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 权限服务定向回归：否定码内部可分辨、安全字段取库中现值、多行/DB 异常不被吞、
 * 分类查询纪律、写路径乐观锁与审计同事务。
 */
class KnowledgePermissionServiceTest {

    private static final long KNOWLEDGE_ID = 14L;
    private static final long USER_ID = 9506L;
    private static final long DEPT_A = 20004L;

    private static final String SQL_SECURITY_SNAPSHOT =
            "SELECT tenant_id, dept_scope_mode, perm_version, indexed_perm_version";
    private static final String SQL_WRITE_SCOPE = "SELECT dept_scope_mode, perm_version FROM ai_knowledge";
    private static final String SQL_ROLE_BIND = "knowledge_ids";
    private static final String SQL_DEPT_SCOPE = "FROM ai_knowledge_dept";
    private static final String SQL_DEPT_VALID = "FROM system_dept";
    private static final String SQL_CLASSIFY = "SELECT 1 FROM ai_knowledge";

    private JdbcTemplate jdbcTemplate;
    private KnowledgePermissionService service;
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
        }).when(jdbcTemplate).query(anyString(), any(RowMapper.class), any(Object[].class));
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            executedSql.add(sql);
            Object scripted = lookup(sql);
            if (scripted instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            return scripted == null ? new ArrayList<>() : scripted;
        }).when(jdbcTemplate).queryForList(anyString(), any(Class.class), any(Object[].class));
        doAnswer(invocation -> 0).when(jdbcTemplate)
                .queryForObject(anyString(), eq(Integer.class), any(Object[].class));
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

    // ========== 否定码：内部可分辨 ==========

    @Test
    @DisplayName("库不存在 → KB_NOT_FOUND；不进入角色绑定查询")
    void nonexistentKnowledge() {
        rowsBySql.put(SQL_SECURITY_SNAPSHOT, new ArrayList<KnowledgePermissionService.KnowledgeSecuritySnapshot>());

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));

        assertEquals(KnowledgeDenyCode.KB_NOT_FOUND.code(), ex.getReasonCode());
        assertTrue(executedSql.stream().noneMatch(sql -> sql.contains(SQL_ROLE_BIND)));
    }

    @Test
    @DisplayName("跨租户读：存在性查询带 tenant_id，他租户库表现为 KB_NOT_FOUND（不泄露存在性）")
    void crossTenantReadsAsNotFound() {
        rowsBySql.put(SQL_SECURITY_SNAPSHOT, new ArrayList<KnowledgePermissionService.KnowledgeSecuritySnapshot>());
        rowsBySql.put(SQL_CLASSIFY, List.of(1));

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));

        assertEquals(KnowledgeDenyCode.KB_NOT_FOUND.code(), ex.getReasonCode(), "对外码唯一");
        assertEquals(KnowledgeDenyInternalReason.TENANT_SCOPE_MISS, ex.getInternalReason(), "内部可分辨");
        assertTrue(executedSql.stream().filter(q -> q.contains("FROM ai_knowledge") && !q.contains(SQL_CLASSIFY))
                        .allMatch(q -> q.contains("tenant_id = ?")),
                "授权用查询必须自带 tenant_id");
    }

    @Test
    @DisplayName("角色未绑定 → ROLE_UNBOUND")
    void roleUnbound() {
        rowsBySql.put(SQL_SECURITY_SNAPSHOT, List.of(snapshot(1L, "ALL", 1L, 1L)));
        rowsBySql.put(SQL_ROLE_BIND, List.of("3,5"));

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));

        assertEquals(KnowledgeDenyCode.ROLE_UNBOUND.code(), ex.getReasonCode());
    }

    @Test
    @DisplayName("部门范围不含用户部门 → DEPT_NOT_IN_SCOPE；无部门用户 → NO_DEPT")
    void departmentDenials() {
        rowsBySql.put(SQL_SECURITY_SNAPSHOT, List.of(snapshot(1L, "CUSTOM", 1L, 1L)));
        rowsBySql.put(SQL_ROLE_BIND, List.of("14"));
        rowsBySql.put(SQL_DEPT_SCOPE, List.of(20003L));
        rowsBySql.put(SQL_DEPT_VALID, List.of(20003L));

        KnowledgeFilterDeniedException notInScope = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("CUSTOM"), user(1L, DEPT_A)));
        assertEquals(KnowledgeDenyCode.DEPT_NOT_IN_SCOPE.code(), notInScope.getReasonCode());

        KnowledgeFilterDeniedException noDept = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("CUSTOM"), user(1L, null)));
        assertEquals(KnowledgeDenyCode.NO_DEPT.code(), noDept.getReasonCode());
    }

    @Test
    @DisplayName("八类否定码命名空间内两两不重复")
    void denyCodesAreDistinct() {
        assertEquals(8, new HashSet<>(List.of(KnowledgeDenyCode.values())).size());
        assertEquals(5, new HashSet<>(List.of(KnowledgeFilterDeniedException.NOT_FOUND,
                KnowledgeFilterDeniedException.TENANT_MISMATCH, KnowledgeFilterDeniedException.ROLE_UNBOUND,
                KnowledgeFilterDeniedException.NO_DEPT, KnowledgeFilterDeniedException.DEPT_NOT_IN_SCOPE)).size());
    }

    // ========== P0：安全字段取库中现值 ==========

    @Test
    @DisplayName("P0：库中 perm=2/indexed=1、传入 DO 为 1/1 → 整库拒绝")
    void securityFieldsComeFromDatabase_notCallerDo() {
        rowsBySql.put(SQL_SECURITY_SNAPSHOT, List.of(snapshot(1L, "ALL", 2L, 1L)));
        rowsBySql.put(SQL_ROLE_BIND, List.of("14"));

        KnowledgeFilterVersionException ex = assertThrows(KnowledgeFilterVersionException.class,
                () -> service.checkAndBuild(knowledge("ALL", 1L, 1L), user(1L, DEPT_A)));

        assertEquals(KnowledgeDenyCode.PERM_VERSION_MISMATCH.code(), ex.getReasonCode());
    }

    @Test
    @DisplayName("P0：库中 mode=CUSTOM 时，传入 DO 写 ALL 也不能绕过（部门不符则拒）")
    void deptScopeModeComesFromDatabase() {
        rowsBySql.put(SQL_SECURITY_SNAPSHOT, List.of(snapshot(1L, "CUSTOM", 1L, 1L)));
        rowsBySql.put(SQL_ROLE_BIND, List.of("14"));
        rowsBySql.put(SQL_DEPT_SCOPE, List.of(20003L));
        rowsBySql.put(SQL_DEPT_VALID, List.of(20003L));

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));

        assertEquals(KnowledgeDenyCode.DEPT_NOT_IN_SCOPE.code(), ex.getReasonCode(),
                "DO 声称 ALL 不得绕过库中 CUSTOM 设置");
    }

    @Test
    @DisplayName("P0 逐字段：tenant_id 取库中值——行内租户与查询条件不符即 DATA_INCONSISTENT")
    void tenantIdFieldComesFromDatabase() {
        // 带 tenant_id 的查询不可能返回他租户行；一旦返回说明数据/查询被破坏，必须 fail-closed
        rowsBySql.put(SQL_SECURITY_SNAPSHOT, List.of(snapshot(2L, "ALL", 1L, 1L)));

        KnowledgeFilterInvariantException ex = assertThrows(KnowledgeFilterInvariantException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));
        assertEquals(KnowledgeInvariantCode.DATA_INCONSISTENT, ex.getInvariantCode());
    }

    @Test
    @DisplayName("P0 逐字段：indexed_perm_version 取库中值——库中 perm=1/indexed=2 也视为版本未就绪")
    void indexedPermVersionComesFromDatabase() {
        // DO 说 1/1 一致，但库中 indexed 落后于 perm 的反向（库中 1/2）同样不得放行
        rowsBySql.put(SQL_SECURITY_SNAPSHOT, List.of(snapshot(1L, "ALL", 1L, 2L)));
        rowsBySql.put(SQL_ROLE_BIND, List.of("14"));

        KnowledgeFilterVersionException ex = assertThrows(KnowledgeFilterVersionException.class,
                () -> service.checkAndBuild(knowledge("ALL", 1L, 1L), user(1L, DEPT_A)));
        assertEquals(KnowledgeDenyCode.PERM_VERSION_MISMATCH.code(), ex.getReasonCode());
    }

    @Test
    @DisplayName("P0 逐字段：库中 1/1、传入 DO 为 2/1（旧快照）→ 放行，版本取库中值")
    void staleCallerVersionDoesNotFailClosed() {
        rowsBySql.put(SQL_SECURITY_SNAPSHOT, List.of(snapshot(1L, "ALL", 1L, 1L)));
        rowsBySql.put(SQL_ROLE_BIND, List.of("14"));

        KnowledgeFilter filter = service.checkAndBuild(knowledge("ALL", 2L, 1L), user(1L, DEPT_A));

        assertEquals(1L, filter.getPermissionVersion(), "权限版本取库中现值");
        assertTrue(filter.isDeptAll());
    }

    // ========== 多行 / DB 异常 ==========

    @Test
    @DisplayName("库主键查出多行 → DATA_INCONSISTENT（不取首行放行）")
    void multipleRowsFailClosed() {
        rowsBySql.put(SQL_SECURITY_SNAPSHOT,
                List.of(snapshot(1L, "ALL", 1L, 1L), snapshot(1L, "ALL", 1L, 1L)));

        KnowledgeFilterInvariantException ex = assertThrows(KnowledgeFilterInvariantException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));
        assertEquals(KnowledgeInvariantCode.DATA_INCONSISTENT, ex.getInvariantCode());
    }

    @Test
    @DisplayName("多行且首行他租户 → 同样 DATA_INCONSISTENT（与行序无关）")
    void multipleRowsFirstRowForeignTenant() {
        rowsBySql.put(SQL_SECURITY_SNAPSHOT,
                List.of(snapshot(2L, "ALL", 1L, 1L), snapshot(1L, "ALL", 1L, 1L)));

        KnowledgeFilterInvariantException ex = assertThrows(KnowledgeFilterInvariantException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));
        assertEquals(KnowledgeInvariantCode.DATA_INCONSISTENT, ex.getInvariantCode());
    }

    @Test
    @DisplayName("权限查询 DB 断连/超时 → 原样上抛（不得吞成“库不可见”）")
    void dbFailuresPropagate() {
        rowsBySql.put(SQL_SECURITY_SNAPSHOT, new CannotGetJdbcConnectionException("db down"));
        assertThrows(CannotGetJdbcConnectionException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));

        rowsBySql.put(SQL_SECURITY_SNAPSHOT, new QueryTimeoutException("slow"));
        assertThrows(QueryTimeoutException.class, () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));
    }

    @Test
    @DisplayName("分类查询纪律：select 1 + limit 1；分类失败时对外码仍是 KB_NOT_FOUND")
    void classificationDiscipline() {
        rowsBySql.put(SQL_SECURITY_SNAPSHOT, new ArrayList<KnowledgePermissionService.KnowledgeSecuritySnapshot>());
        rowsBySql.put(SQL_CLASSIFY, new CannotGetJdbcConnectionException("classifier down"));

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.checkAndBuild(knowledge("ALL"), user(1L, DEPT_A)));

        assertEquals(KnowledgeDenyCode.KB_NOT_FOUND.code(), ex.getReasonCode(), "分类失败不得改变对外码");
        assertEquals(KnowledgeDenyInternalReason.CLASSIFICATION_FAILED, ex.getInternalReason());
        assertTrue(executedSql.stream().anyMatch(q -> q.contains(SQL_CLASSIFY)
                && q.contains("LIMIT 1") && q.contains("id = ?")), "分类查询必须是 select 1 + limit 1");
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("正常放行：凭证绑定库与租户")
    void authorizeSuccess() {
        rowsBySql.put(SQL_SECURITY_SNAPSHOT, List.of(snapshot(1L, "ALL", 1L, 1L)));
        rowsBySql.put(SQL_ROLE_BIND, List.of("3,14"));

        AuthorizedKnowledge authorized = service.authorize(knowledge("ALL"), user(1L, DEPT_A));

        assertEquals(KNOWLEDGE_ID, authorized.knowledge().getId());
        assertEquals(1L, authorized.filter().getTenantId());
        assertTrue(authorized.filter().isDeptAll());
    }

    @Test
    @DisplayName("空入参：knowledge=null → CONFIG_INVALID；loginUser=null → NO_LOGIN_CONTEXT")
    void nullInputs() {
        assertThrows(KnowledgeFilterConfigException.class, () -> service.authorize(null, user(1L, DEPT_A)));
        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.authorize(knowledge("ALL"), null));
        assertEquals(KnowledgeDenyCode.NO_LOGIN_CONTEXT.code(), ex.getReasonCode());
    }

    // ========== 写路径：租户守卫 / 乐观锁 / 审计 ==========

    @Test
    @DisplayName("跨租户变更 → 拒绝，零查库零写入")
    void updateCrossTenantRejected() {
        TenantContextHolder.setTenantId(2L);

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.updateDeptScope(KNOWLEDGE_ID, 1L, "ALL", List.of(), "probe"));
        assertEquals(KnowledgeDenyCode.TENANT_MISMATCH.code(), ex.getReasonCode());

        TenantContextHolder.setTenantId(1L);
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
        assertTrue(executedSql.isEmpty(), "跨租户在查库之前就应拒绝");
    }

    @Test
    @DisplayName("无租户上下文 → 拒绝（fail-closed）")
    void updateWithoutTenantContext() {
        TenantContextHolder.clear();

        assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.updateDeptScope(KNOWLEDGE_ID, 1L, "ALL", List.of(), "probe"));
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("库不存在于该租户 → KB_NOT_FOUND，零写入")
    void updateKnowledgeNotFound() {
        rowsBySql.put(SQL_WRITE_SCOPE, new ArrayList<KnowledgePermissionService.ScopeRow>());

        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> service.updateDeptScope(KNOWLEDGE_ID, 1L, "ALL", List.of(), "probe"));
        assertEquals(KnowledgeDenyCode.KB_NOT_FOUND.code(), ex.getReasonCode());
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("P0 乐观锁冲突：UPDATE 影响 0 行 → CONCURRENT_MODIFICATION，且不写审计")
    void updateVersionConflictRejected() {
        rowsBySql.put(SQL_WRITE_SCOPE, List.of(new KnowledgePermissionService.ScopeRow("ALL", 7L)));
        rowsBySql.put(SQL_DEPT_VALID, List.of(DEPT_A));
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(0);

        KnowledgeFilterInvariantException ex = assertThrows(KnowledgeFilterInvariantException.class,
                () -> service.updateDeptScope(KNOWLEDGE_ID, 1L, "CUSTOM", List.of(DEPT_A), "probe"));

        assertEquals(KnowledgeInvariantCode.CONCURRENT_MODIFICATION, ex.getInvariantCode());
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, atLeastOnce()).update(sql.capture(), any(Object[].class));
        assertTrue(sql.getAllValues().stream().filter(s -> s.startsWith("UPDATE ai_knowledge"))
                        .allMatch(s -> s.contains("AND perm_version = ?")),
                "UPDATE 必须带改前 perm_version 条件");
        assertTrue(sql.getAllValues().stream().noneMatch(s -> s.contains("system_operate_log")),
                "冲突时不得写审计");
    }

    @Test
    @DisplayName("P0：UPDATE 影响行数 >1（唯一约束被破坏）同样 fail-closed，不写审计")
    void updateMultipleRowsAffectedFailsClosed() {
        rowsBySql.put(SQL_WRITE_SCOPE, List.of(new KnowledgePermissionService.ScopeRow("ALL", 1L)));
        rowsBySql.put(SQL_DEPT_VALID, List.of(DEPT_A));
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(2);

        KnowledgeFilterInvariantException ex = assertThrows(KnowledgeFilterInvariantException.class,
                () -> service.updateDeptScope(KNOWLEDGE_ID, 1L, "CUSTOM", List.of(DEPT_A), "probe"));

        assertEquals(KnowledgeInvariantCode.CONCURRENT_MODIFICATION, ex.getInvariantCode());
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, atLeastOnce()).update(sql.capture(), any(Object[].class));
        assertTrue(sql.getAllValues().stream().noneMatch(s -> s.contains("system_operate_log")));
    }

    @Test
    @DisplayName("值未变 → 不递增版本、不写审计")
    void updateUnchanged() {
        rowsBySql.put(SQL_WRITE_SCOPE, List.of(new KnowledgePermissionService.ScopeRow("CUSTOM", 3L)));
        rowsBySql.put(SQL_DEPT_SCOPE, List.of(DEPT_A));
        rowsBySql.put(SQL_DEPT_VALID, List.of(DEPT_A));

        service.updateDeptScope(KNOWLEDGE_ID, 1L, "CUSTOM", List.of(DEPT_A), "probe");

        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("CUSTOM 部门非法/跨租户 → CONFIG_INVALID，零写入")
    void updateForeignDepartmentRejected() {
        rowsBySql.put(SQL_WRITE_SCOPE, List.of(new KnowledgePermissionService.ScopeRow("ALL", 1L)));
        rowsBySql.put(SQL_DEPT_VALID, new ArrayList<Long>());

        assertThrows(KnowledgeFilterConfigException.class,
                () -> service.updateDeptScope(KNOWLEDGE_ID, 1L, "CUSTOM", List.of(99999L), "probe"));
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("审计写入失败 → 异常上抛（事务回滚由 IT 验证）")
    void updateAuditFailurePropagates() {
        rowsBySql.put(SQL_WRITE_SCOPE, List.of(new KnowledgePermissionService.ScopeRow("ALL", 1L)));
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
    @DisplayName("第0部分：有登录态时审计 user_id=调用者、trace_id=当前 trace、creator 同源派生")
    void auditUsesRealActorAndTrace() {
        rowsBySql.put(SQL_WRITE_SCOPE, List.of(new KnowledgePermissionService.ScopeRow("ALL", 5L)));
        rowsBySql.put(SQL_DEPT_VALID, List.of(DEPT_A));
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);

        LoginUser loginUser = user(1L, DEPT_A);
        loginUser.setInfo(Map.of(LoginUser.INFO_KEY_DEPT_ID, String.valueOf(DEPT_A),
                LoginUser.INFO_KEY_NICKNAME, "张工"));
        org.springframework.security.core.context.SecurityContextHolder.getContext()
                .setAuthentication(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        loginUser, null, java.util.List.of()));
        org.slf4j.MDC.put("traceId", "trace-abc-123");
        try {
            service.updateDeptScope(KNOWLEDGE_ID, 1L, "CUSTOM", List.of(DEPT_A), "probe-audit");
        } finally {
            org.slf4j.MDC.remove("traceId");
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }

        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("system_operate_log"), args.capture());
        Object[] values = args.getValue();
        assertEquals("trace-abc-123", values[0], "trace_id 取当前链路上下文");
        assertEquals(USER_ID, ((Number) values[1]).longValue(), "user_id 取登录用户");
        assertEquals("张工", values[9], "creator 与 user_id 同源派生（昵称展示）");
    }

    @Test
    @DisplayName("第0部分：无登录上下文直调 → user_id=0、trace_id 空、creator 标明来源（不伪造真实用户）")
    void auditWithoutLoginContext() {
        rowsBySql.put(SQL_WRITE_SCOPE, List.of(new KnowledgePermissionService.ScopeRow("ALL", 5L)));
        rowsBySql.put(SQL_DEPT_VALID, List.of(DEPT_A));
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);
        org.springframework.security.core.context.SecurityContextHolder.clearContext();

        service.updateDeptScope(KNOWLEDGE_ID, 1L, "CUSTOM", List.of(DEPT_A), "probe-no-login");

        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("system_operate_log"), args.capture());
        Object[] values = args.getValue();
        assertEquals("", values[0], "trace 取不到写空串（列 NOT NULL），不造假值");
        assertEquals(0L, ((Number) values[1]).longValue(), "无登录上下文 user_id=0");
        assertEquals("system:no-login-context", values[9], "creator 标明来源");
    }

    @Test
    @DisplayName("正常变更：版本 +1、审计为最后一笔写入、业务写入全带 tenant_id")
    void updateHappyPath() {
        rowsBySql.put(SQL_WRITE_SCOPE, List.of(new KnowledgePermissionService.ScopeRow("ALL", 5L)));
        rowsBySql.put(SQL_DEPT_VALID, List.of(DEPT_A));
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);

        service.updateDeptScope(KNOWLEDGE_ID, 1L, "CUSTOM", List.of(DEPT_A), "probe-change");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, atLeastOnce()).update(sql.capture(), any(Object[].class));
        List<String> writes = sql.getAllValues();
        assertTrue(writes.stream().anyMatch(s -> s.contains("perm_version = perm_version + 1")));
        assertTrue(writes.stream().anyMatch(s -> s.contains("INSERT INTO system_operate_log")));
        assertTrue(writes.get(writes.size() - 1).contains("system_operate_log"), "审计必须最后写");
        assertTrue(writes.stream().filter(s -> !s.contains("system_operate_log"))
                .allMatch(s -> s.contains("tenant_id")), "业务写入必须带 tenant_id");
    }

    // ========== helpers ==========

    private static KnowledgePermissionService.KnowledgeSecuritySnapshot snapshot(Long tenantId, String mode,
                                                                               Long perm, Long indexed) {
        return new KnowledgePermissionService.KnowledgeSecuritySnapshot(tenantId, mode, perm, indexed);
    }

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