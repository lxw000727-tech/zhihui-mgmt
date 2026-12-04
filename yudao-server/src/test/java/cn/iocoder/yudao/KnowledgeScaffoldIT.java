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