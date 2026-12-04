package cn.iocoder.yudao;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KeywordRetrievalService;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RouteResult;
import io.milvus.client.MilvusServiceClient;
import io.milvus.param.ConnectParam;
import io.milvus.param.collection.DescribeCollectionParam;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 集成测试脚手架自验收（真实 MySQL + Redis + ES + Milvus）。
 * 默认不跑（类名 *IT，surefire 默认不匹配）；显式执行：
 * mvn -pl yudao-server -Dtest=KnowledgeScaffoldIT test
 *
 * 进程被杀导致 tearDown 未执行时，按 runId 手动清理（把 &lt;runId&gt; 换成实际值）：
 * <pre>
 * SET @rid = '&lt;runId&gt;';
 * DELETE ur FROM system_user_role ur JOIN ai_chat_role r ON r.id = ur.role_id
 *   WHERE r.name LIKE CONCAT('IT-ROLE-%', @rid);
 * DELETE FROM ai_chat_role    WHERE name LIKE CONCAT('IT-ROLE-%', @rid);
 * DELETE s FROM ai_knowledge_segment s JOIN ai_knowledge k ON k.id = s.knowledge_id
 *   WHERE k.name LIKE CONCAT('IT-KB-%', @rid);
 * DELETE d FROM ai_knowledge_document d JOIN ai_knowledge k ON k.id = d.knowledge_id
 *   WHERE k.name LIKE CONCAT('IT-KB-%', @rid);
 * DELETE kd FROM ai_knowledge_dept kd JOIN ai_knowledge k ON k.id = kd.knowledge_id
 *   WHERE k.name LIKE CONCAT('IT-KB-%', @rid);
 * DELETE FROM ai_knowledge    WHERE name LIKE CONCAT('IT-KB-%', @rid);
 * </pre>
 */
@Tag("integration")
@SpringBootTest(classes = cn.iocoder.yudao.server.YudaoServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"local", "integration"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@org.junit.jupiter.api.TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation.class)
class KnowledgeScaffoldIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private KnowledgePermissionService permissionService;
    @Autowired
    private KeywordRetrievalService keywordRetrievalService;
    @Autowired
    private cn.iocoder.yudao.module.ai.service.knowledge.retrieval.VectorRetrievalService vectorRetrievalService;

    private String runId;
    private Long knowledgeId;
    private Long documentId;
    private Long segmentId;
    private Long roleId;
    private boolean started;

    @BeforeAll
    void setUp() {
        // updateDeptScope 的租户守卫要求上下文租户与传入 tenantId 一致；无条件设为租户 1（本批只用租户 1）
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
        runId = "it" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        long start = System.currentTimeMillis();
        try {
            // 1. MySQL
            assertEquals(1, jdbcTemplate.queryForObject("SELECT 1", Integer.class));
            // 2. ES
            HttpResponse<String> es = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create("http://192.168.150.101:9200")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, es.statusCode());
            assertTrue(es.body().contains("8.15.3"));
            // 3. Milvus
            MilvusServiceClient milvus = new MilvusServiceClient(ConnectParam.newBuilder()
                    .withHost("192.168.150.101").withPort(19530).build());
            try {
                assertEquals(0, milvus.describeCollection(DescribeCollectionParam.newBuilder()
                        .withCollectionName("tuopu_knowledge_segment").build()).getStatus());
            } finally {
                milvus.close();
            }

            // 4. fixture：测试库 + 文档 + 分段（唯一 runId）
            knowledgeId = insertReturningId("INSERT INTO ai_knowledge (name, description, embedding_model_id, "
                            + "embedding_model, top_k, similarity_threshold, status, dept_scope_mode, perm_version, "
                            + "indexed_perm_version, tenant_id) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                    "IT-KB-" + runId, "integration fixture", 3L, "text-embedding-v3", 5, 0.5, 0,
                    "ALL", 1L, 1L, 1L);
            documentId = insertReturningId("INSERT INTO ai_knowledge_document (knowledge_id, name, url, content, "
                            + "content_length, tokens, segment_max_tokens, status, tenant_id) VALUES (?,?,?,?,?,?,?,?,?)",
                    knowledgeId, "IT-DOC-" + runId, "http://127.0.0.1/it-" + runId + ".md",
                    "集成测试标记 " + runId, 20, 10, 800, 0, 1L);
            segmentId = insertReturningId("INSERT INTO ai_knowledge_segment (knowledge_id, document_id, content, "
                            + "content_length, vector_id, tokens, status, tenant_id) VALUES (?,?,?,?,?,?,?,?)",
                    knowledgeId, documentId, "集成测试标记 " + runId, 20, "", 10, 0, 1L);

            // 5. 测试聊天角色并绑定两个不同部门用户
            roleId = insertReturningId("INSERT INTO ai_chat_role (name, avatar, category, description, system_message, "
                            + "model_id, knowledge_ids, public_status, sort, status, tenant_id) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                    "IT-ROLE-" + runId, "http://127.0.0.1/a.png", "test", "it", "it",
                    7L, String.valueOf(knowledgeId), true, 1, 0, 1L);
            jdbcTemplate.update("INSERT INTO system_user_role (user_id, role_id, tenant_id, deleted) VALUES (?,?,?,0)",
                    9502L, roleId, 1L);
            jdbcTemplate.update("INSERT INTO system_user_role (user_id, role_id, tenant_id, deleted) VALUES (?,?,?,0)",
                    9506L, roleId, 1L);

            // 6. 设 CUSTOM 只给部门 A（9506 的 20004）
            permissionService.updateDeptScope(knowledgeId, 1L, "CUSTOM", List.of(20004L), "it-runner");
            // 权限判定改为取库中现值后，必须把 indexed_perm_version 对齐（模拟重索引完成）
            jdbcTemplate.update("UPDATE ai_knowledge SET indexed_perm_version = perm_version WHERE id = ?",
                    knowledgeId);
            started = true;
            System.out.println("[scaffold] beans permission=" + permissionService.getClass().getName()
                    + " keyword=" + keywordRetrievalService.getClass().getName()
                    + " vector=" + vectorRetrievalService.getClass().getName());
            System.out.println("[scaffold] startup+fixture ms=" + (System.currentTimeMillis() - start)
                    + " knowledgeId=" + knowledgeId + " runId=" + runId);
        } catch (Exception ex) {
            throw new AssertionError("scaffold setup failed: " + ex, ex);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(1)
    void permissionChain_realKeywordService() {
        assertTrue(started, "setup not started");
        // 部门 A（20004）可见
        loginUser(9506L, 20004L);
        RouteResult hitA = keywordRetrievalService.retrieve(loadKnowledge(), "集成测试标记 " + runId, 5);
        assertEquals(RouteResult.RouteStatus.OK, hitA.status(), "dept A should be allowed");
        assertFalse(hitA.hits().isEmpty(), "dept A should retrieve fixture segment");
        // 部门 B（20003）不可见
        loginUser(9502L, 20003L);
        RouteResult hitB = keywordRetrievalService.retrieve(loadKnowledge(), "集成测试标记 " + runId, 5);
        assertEquals(RouteResult.RouteStatus.EXCLUDED, hitB.status(), "dept B must be excluded");
        assertTrue(hitB.hits().isEmpty(), "dept B must not retrieve CUSTOM fixture");
    }

    @Test
    @org.junit.jupiter.api.Order(2)
    @DisplayName("真实并发：两个 updateDeptScope 同库，一个成功、一个乐观锁冲突；失败方整体回滚无审计残留")
    void concurrentDeptScopeUpdate() throws Exception {
        assertTrue(started, "setup not started");
        long kid = knowledgeId;
        long permBefore = jdbcTemplate.queryForObject(
                "SELECT perm_version FROM ai_knowledge WHERE id = ?", Long.class, kid);
        Integer auditBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM system_operate_log WHERE type='AI_KB_PERM' AND biz_id = ?",
                Integer.class, kid);

        javax.sql.DataSource dataSource = jdbcTemplate.getDataSource();
        assertNotNull(dataSource);

        // 1) 主线程持行锁并把版本推进一格：模拟“另一个写入者已提交”
        java.util.concurrent.CountDownLatch blockerReady = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch releaseBlocker = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<Throwable> blockerError =
                new java.util.concurrent.atomic.AtomicReference<>();
        Thread blocker = new Thread(() -> {
            try (java.sql.Connection connection = dataSource.getConnection()) {
                connection.setAutoCommit(false);
                try (java.sql.PreparedStatement lock = connection.prepareStatement(
                        "SELECT id FROM ai_knowledge WHERE id = ? FOR UPDATE")) {
                    lock.setLong(1, kid);
                    lock.executeQuery().close(); // 拿到行锁
                }
                // 在**未提交**状态下推进版本：其它事务的普通 SELECT 仍看到旧值 P，其 UPDATE 会阻塞
                try (java.sql.PreparedStatement bump = connection.prepareStatement(
                        "UPDATE ai_knowledge SET perm_version = perm_version + 1 WHERE id = ? AND tenant_id = 1")) {
                    bump.setLong(1, kid);
                    bump.executeUpdate();
                }
                blockerReady.countDown();
                releaseBlocker.await(15, java.util.concurrent.TimeUnit.SECONDS);
                connection.commit();
            } catch (Throwable ex) {
                blockerError.set(ex);
                blockerReady.countDown();
            }
        }, "it-row-locker");
        blocker.start();
        assertTrue(blockerReady.await(15, java.util.concurrent.TimeUnit.SECONDS), "行锁未就绪");

        // 2) 服务线程在锁未释放时完成“读版本”，随后卡在 UPDATE 上
        java.util.concurrent.atomic.AtomicInteger success = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<Throwable> failure =
                new java.util.concurrent.atomic.AtomicReference<>();
        Thread serviceThread = new Thread(() -> {
            cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
            try {
                // 请求与当前不同的部门集合，才能走到 UPDATE（值未变会短路，不产生写）
                permissionService.updateDeptScope(kid, 1L, "CUSTOM", List.of(20003L), "concurrent-loser");
                success.incrementAndGet();
            } catch (Throwable ex) {
                failure.compareAndSet(null, ex);
            } finally {
                cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.clear();
            }
        }, "it-service-victim");
        serviceThread.start();
        // blocker 的版本推进在未提交状态持有行锁：服务线程必定读到旧版本 P 并卡在 UPDATE 上。
        // 给它 1s 完成“读 + 进入 UPDATE”，随后释放锁提交，条件失效 → 0 行冲突（端到端结果由下方断言兜底）。
        Thread.sleep(1000);

        // 3) 释放行锁并提交版本推进：服务线程的 UPDATE 条件失效 → 0 行
        releaseBlocker.countDown();
        blocker.join(20_000);
        serviceThread.join(20_000);
        assertNull(blockerError.get(), "持锁线程异常：" + blockerError.get());

        assertEquals(0, success.get(), "被行锁排队的那个事务必须因版本变化失败");
        assertInstanceOf(cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterInvariantException.class,
                failure.get(), "失败方必须是乐观锁冲突：实际 " + failure.get());
        assertEquals(cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeInvariantCode
                        .CONCURRENT_MODIFICATION,
                ((cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterInvariantException)
                        failure.get()).getInvariantCode());

        // 4) 失败方整体回滚：版本只被 blocker 推进一次、审计未增加、部门行未被改写
        long permAfterFailure = jdbcTemplate.queryForObject(
                "SELECT perm_version FROM ai_knowledge WHERE id = ?", Long.class, kid);
        assertEquals(permBefore + 1, permAfterFailure, "失败方不得递增版本");
        Integer auditAfterFailure = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM system_operate_log WHERE type='AI_KB_PERM' AND biz_id = ?",
                Integer.class, kid);
        assertEquals(auditBefore, auditAfterFailure, "失败方不得写审计（整体回滚）");
        List<Long> deptAfterFailure = jdbcTemplate.queryForList(
                "SELECT dept_id FROM ai_knowledge_dept WHERE knowledge_id = ? AND tenant_id = 1", Long.class, kid);
        assertEquals(List.of(20004L), deptAfterFailure, "失败方不得改动部门行");

        // 5) 冲突后显式重读再写一次 → 成功（证明“不可自动重试、由上层重读”的路径可用）
        permissionService.updateDeptScope(kid, 1L, "CUSTOM", List.of(20003L), "concurrent-winner");
        Integer auditAfterRetry = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM system_operate_log WHERE type='AI_KB_PERM' AND biz_id = ?",
                Integer.class, kid);
        assertEquals(auditBefore + 1, auditAfterRetry, "重读后成功写入恰好一条审计");
        assertEquals(List.of(20003L), jdbcTemplate.queryForList(
                "SELECT dept_id FROM ai_knowledge_dept WHERE knowledge_id = ? AND tenant_id = 1", Long.class, kid));

        // 6) 恢复给后续用例/清理：部门 A + 版本对齐，避免污染
        permissionService.updateDeptScope(kid, 1L, "CUSTOM", List.of(20004L), "concurrent-restore");
        jdbcTemplate.update("UPDATE ai_knowledge SET indexed_perm_version = perm_version WHERE id = ?", kid);
    }

    @Test
    @org.junit.jupiter.api.Order(3)
    @DisplayName("第0部分：真实会话调用后审计行 user_id=调用者 id、trace_id 与请求 trace 一致")
    void auditRowCarriesRealActorAndTrace() {
        assertTrue(started, "setup not started");
        Long kid = knowledgeId;
        // 构造真实会话：登录用户 + 请求 trace（Web 层会把 trace 放入 MDC）
        loginUser(9506L, 20004L);
        org.slf4j.MDC.put("traceId", "it-trace-42");
        try {
            permissionService.updateDeptScope(kid, 1L, "CUSTOM", List.of(20003L), "it-audit-actor");
            jdbcTemplate.update("UPDATE ai_knowledge SET indexed_perm_version = perm_version WHERE id = ?", kid);

            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "SELECT user_id, trace_id, creator, tenant_id FROM system_operate_log "
                            + "WHERE type = 'AI_KB_PERM' AND biz_id = ? ORDER BY id DESC LIMIT 1", kid);
            assertEquals(9506L, ((Number) row.get("user_id")).longValue(), "user_id 必须是调用者");
            assertEquals("it-trace-42", row.get("trace_id"), "trace_id 必须与请求 trace 一致");
            assertNotEquals("system:no-login-context", row.get("creator"), "有会话时 creator 同源派生");
            assertEquals(1L, ((Number) row.get("tenant_id")).longValue());

            // 恢复部门范围，避免影响后续清理
            permissionService.updateDeptScope(kid, 1L, "CUSTOM", List.of(20004L), "it-audit-restore");
            jdbcTemplate.update("UPDATE ai_knowledge SET indexed_perm_version = perm_version WHERE id = ?", kid);
        } finally {
            org.slf4j.MDC.remove("traceId");
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    @org.junit.jupiter.api.Order(4)
    @DisplayName("例11：审计写失败 → 权限变更整体回滚（版本不变、部门行不变、无半条审计）")
    void auditFailureRollsBackWholeChange() {
        assertTrue(started, "setup not started");
        Long kid = knowledgeId;
        long permBefore = jdbcTemplate.queryForObject(
                "SELECT perm_version FROM ai_knowledge WHERE id = ?", Long.class, kid);
        List<Long> deptsBefore = jdbcTemplate.queryForList(
                "SELECT dept_id FROM ai_knowledge_dept WHERE knowledge_id = ? AND tenant_id = 1", Long.class, kid);
        Integer auditBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM system_operate_log WHERE type='AI_KB_PERM' AND biz_id = ?",
                Integer.class, kid);

        // 用临时触发器让审计 INSERT 必然失败（仅命中本用例的 creator），验证真实事务回滚
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_it_fail_audit");
        // creator 由登录态派生（无会话时为 system:no-login-context），因此按 biz_id + sub_type 精确命中本用例
        jdbcTemplate.execute("CREATE TRIGGER trg_it_fail_audit BEFORE INSERT ON system_operate_log FOR EACH ROW "
                + "BEGIN IF NEW.biz_id = " + kid + " AND NEW.sub_type = 'UPDATE_DEPT_SCOPE' "
                + "AND NEW.creator = 'system:no-login-context' THEN "
                + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'injected audit failure'; END IF; END");
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        try {
            assertThrows(RuntimeException.class, () -> {
                cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
                permissionService.updateDeptScope(kid, 1L, "CUSTOM", List.of(20003L), "it-audit-fail");
            }, "审计写失败必须上抛并回滚");
        } finally {
            jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_it_fail_audit");
        }

        assertEquals(permBefore, jdbcTemplate.queryForObject(
                "SELECT perm_version FROM ai_knowledge WHERE id = ?", Long.class, kid), "版本必须回滚");
        assertEquals(deptsBefore, jdbcTemplate.queryForList(
                "SELECT dept_id FROM ai_knowledge_dept WHERE knowledge_id = ? AND tenant_id = 1", Long.class, kid),
                "部门行必须回滚");
        assertEquals(auditBefore, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM system_operate_log WHERE type='AI_KB_PERM' AND biz_id = ?",
                Integer.class, kid), "不得残留半条审计");
    }

    @AfterAll
    void tearDown() {
        // 不设 started 门：setUp 任一步失败时，已插入的行同样必须清掉；逐项判非空，避免误删
        try {
            if (roleId != null) {
                jdbcTemplate.update("DELETE FROM system_user_role WHERE role_id = ?", roleId);
                jdbcTemplate.update("DELETE FROM ai_chat_role WHERE id = ?", roleId);
            }
            if (segmentId != null) {
                jdbcTemplate.update("DELETE FROM ai_knowledge_segment WHERE id = ?", segmentId);
            }
            if (documentId != null) {
                jdbcTemplate.update("DELETE FROM ai_knowledge_document WHERE id = ?", documentId);
            }
            if (knowledgeId != null) {
                jdbcTemplate.update("DELETE FROM ai_knowledge_dept WHERE knowledge_id = ?", knowledgeId);
                jdbcTemplate.update("DELETE FROM ai_knowledge WHERE id = ?", knowledgeId);
            }
        } catch (Exception ex) {
            System.err.println("[scaffold] teardown failed: " + ex);
            throw ex;
        }
        // 残留断言（独立于上面的删除，便于定位是哪张表没清干净）
        if (knowledgeId != null) {
            assertEquals(0, count("ai_knowledge", "id", knowledgeId));
            assertEquals(0, count("ai_knowledge_dept", "knowledge_id", knowledgeId));
        }
        if (documentId != null) {
            assertEquals(0, count("ai_knowledge_document", "id", documentId));
        }
        if (segmentId != null) {
            assertEquals(0, count("ai_knowledge_segment", "id", segmentId));
        }
        if (roleId != null) {
            assertEquals(0, count("ai_chat_role", "id", roleId));
            assertEquals(0, count("system_user_role", "role_id", roleId));
        }
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.clear();
    }

    private AiKnowledgeDO loadKnowledge() {
        return new AiKnowledgeDO().setId(knowledgeId).setName("IT-KB-" + runId)
                .setDeptScopeMode("CUSTOM").setPermVersion(2L).setIndexedPermVersion(2L);
    }

    private LoginUser loginUser(Long userId, Long deptId) {
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
        LoginUser user = new LoginUser();
        user.setId(userId);
        user.setTenantId(1L);
        user.setUserType(2);
        Map<String, String> info = new HashMap<>();
        info.put("deptId", String.valueOf(deptId));
        user.setInfo(info);
        SecurityFrameworkUtils.setLoginUser(user, new MockHttpServletRequest());
        return user;
    }

    private int count(String table, String column, Long id) {
        Integer c = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?",
                Integer.class, id);
        return c == null ? 0 : c;
    }

    private Long insertReturningId(String sql, Object... args) {
        return jdbcTemplate.execute((org.springframework.jdbc.core.ConnectionCallback<Long>) con -> {
            try (PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                for (int i = 0; i < args.length; i++) {
                    ps.setObject(i + 1, args[i]);
                }
                ps.executeUpdate();
                try (java.sql.ResultSet rs = ps.getGeneratedKeys()) {
                    assertTrue(rs.next(), "no generated key");
                    return rs.getLong(1);
                }
            }
        });
    }
}