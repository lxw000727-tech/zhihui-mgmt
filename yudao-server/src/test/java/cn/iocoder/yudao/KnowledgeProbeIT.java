package cn.iocoder.yudao;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KeywordRetrievalService;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RouteResult;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.VectorRetrievalService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import org.junit.jupiter.api.*;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 尾单 1 实活探针：真实 MySQL/ES/Milvus/Redis + 真实权限/检索服务。
 * 类名 *IT，默认不跑；显式：mvn -pl yudao-server -Dtest=KnowledgeProbeIT test
 */
@Tag("integration")
@SpringBootTest(classes = cn.iocoder.yudao.server.YudaoServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"local", "integration"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class KnowledgeProbeIT {

    private static final long DEPT_A = 20004L;
    private static final long DEPT_B = 20003L;
    private static final long USER_A = 9506L;
    private static final long USER_B = 9502L;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private KnowledgePermissionService permissionService;
    @Autowired private KeywordRetrievalService keywordService;
    @Autowired private VectorRetrievalService vectorService;
    @Autowired private AiModelService modelService;

    private String runId;
    private Long knowledgeId;
    private Long documentId;
    private Long segmentId;
    private Long roleId;
    private Long auditId;

    @BeforeAll
    void setUp() throws Exception {
        runId = "probe" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        TenantContextHolder.setTenantId(1L);
        assertEquals(1, jdbc.queryForObject("SELECT 1", Integer.class));
        knowledgeId = insert("INSERT INTO ai_knowledge (name, description, embedding_model_id, embedding_model, "
                        + "top_k, similarity_threshold, status, dept_scope_mode, perm_version, indexed_perm_version, tenant_id) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                "IT-PROBE-KB-" + runId, "probe", 3L, "text-embedding-v3", 5, 0.1, 0, "ALL", 1L, 1L, 1L);
        documentId = insert("INSERT INTO ai_knowledge_document (knowledge_id, name, url, content, content_length, "
                        + "tokens, segment_max_tokens, status, tenant_id) VALUES (?,?,?,?,?,?,?,?,?)",
                knowledgeId, "IT-PROBE-DOC-" + runId, "http://127.0.0.1/p.md",
                "探针标记 " + runId, 10, 5, 800, 0, 1L);
        segmentId = insert("INSERT INTO ai_knowledge_segment (knowledge_id, document_id, content, content_length, "
                        + "vector_id, tokens, status, tenant_id) VALUES (?,?,?,?,?,?,?,?)",
                knowledgeId, documentId, "探针标记 " + runId, 10, "", 5, 0, 1L);
        roleId = insert("INSERT INTO ai_chat_role (name, avatar, category, description, system_message, model_id, "
                        + "knowledge_ids, public_status, sort, status, tenant_id) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                "IT-PROBE-ROLE-" + runId, "http://127.0.0.1/a.png", "test", "it", "it",
                7L, knowledgeId + ",3", true, 1, 0, 1L);
        jdbc.update("INSERT INTO system_user_role (user_id, role_id, tenant_id, deleted) VALUES (?,?,?,0)", USER_A, roleId, 1L);
        jdbc.update("INSERT INTO system_user_role (user_id, role_id, tenant_id, deleted) VALUES (?,?,?,0)", USER_B, roleId, 1L);
        permissionService.updateDeptScope(knowledgeId, 1L, "CUSTOM", List.of(DEPT_A), "probe-setup");
        jdbc.update("UPDATE ai_knowledge SET indexed_perm_version = perm_version WHERE id=?", knowledgeId);

        // 向量：写入 True SimpleVectorStore（真实 embedding），metadata 与生产一致
        VectorStore store = modelService.getOrCreateVectorStore(3L, Map.of(
                "knowledgeId", String.class, "documentId", String.class, "segmentId", String.class));
        Map<String, Object> meta = new HashMap<>();
        meta.put("knowledgeId", String.valueOf(knowledgeId));
        meta.put("documentId", String.valueOf(documentId));
        meta.put("segmentId", String.valueOf(segmentId));
        store.add(List.of(new Document(String.valueOf(segmentId), "探针标记 " + runId, meta)));
        System.out.println("[probe] setup knowledgeId=" + knowledgeId + " segmentId=" + segmentId
                + " runId=" + runId);
    }

    @Test
    @Order(1)
    void vectorDeptAB() {
        try {
            VectorStore dbg = modelService.getOrCreateVectorStore(3L, Map.of(
                    "knowledgeId", String.class, "documentId", String.class, "segmentId", String.class));
            System.out.println("[probe] vector store debug size=" + dbg.similaritySearch(
                    org.springframework.ai.vectorstore.SearchRequest.builder().query("探针标记 " + runId).topK(5).build()).size());
        } catch (Exception e) { System.out.println("[probe] vector debug fail " + e); }
        setUser(USER_A, DEPT_A);
        RouteResult a = vectorService.retrieve(loadKnowledge(), "探针标记 " + runId, 5);
        assertEquals(RouteResult.RouteStatus.OK, a.status(), "dept A vector should be allowed");
        assertTrue(a.hits().stream().anyMatch(h -> Objects.equals(h.segmentId(), segmentId)), "dept A vector miss");
        setUser(USER_B, DEPT_B);
        RouteResult b = vectorService.retrieve(loadKnowledge(), "探针标记 " + runId, 5);
        assertEquals(RouteResult.RouteStatus.EXCLUDED, b.status(), "dept B must be excluded");
        assertTrue(b.hits().isEmpty(), "dept B got vector");
    }

    @Test
    @Order(2)
    void forgedAndUnknownKnowledge() {
        setUser(USER_A, DEPT_A);
        // 真实存在但未绑定（id=4），随机不存在 999999
        for (Long id : List.of(4L, 999999L)) {
            AiKnowledgeDO kb = loadKnowledge(); kb.setId(id);
            RouteResult keywordResult = keywordService.retrieve(kb, "采购", 5);
            RouteResult vectorResult = vectorService.retrieve(kb, "采购", 5);
            assertEquals(RouteResult.RouteStatus.EXCLUDED, keywordResult.status(), "keyword denied k=" + id);
            assertEquals(RouteResult.RouteStatus.EXCLUDED, vectorResult.status(), "vector denied k=" + id);
            assertTrue(keywordResult.hits().isEmpty(), "keyword leaked k=" + id);
            assertTrue(vectorResult.hits().isEmpty(), "vector leaked k=" + id);
        }
    }

    @Test
    @Order(3)
    void emptyDeptListRejected() {
        setUser(USER_A, DEPT_A);
        String before = jdbc.queryForObject("SELECT dept_scope_mode FROM ai_knowledge WHERE id=?", String.class, knowledgeId);
        assertThrows(RuntimeException.class,
                () -> permissionService.updateDeptScope(knowledgeId, 1L, "CUSTOM", Collections.emptyList(), "probe"));
        assertEquals(before, jdbc.queryForObject("SELECT dept_scope_mode FROM ai_knowledge WHERE id=?", String.class, knowledgeId));
    }

    @Test
    @Order(4)
    void crossTenantRejected() {
        Integer before = jdbc.queryForObject("SELECT COUNT(*) FROM system_operate_log WHERE type='AI_KB_PERM' AND biz_id=?",
                Integer.class, knowledgeId);
        TenantContextHolder.setTenantId(2L);
        assertThrows(KnowledgeFilterDeniedException.class,
                () -> permissionService.updateDeptScope(knowledgeId, 1L, "CUSTOM", List.of(DEPT_B), "probe"));
        TenantContextHolder.setTenantId(1L);
        assertEquals("CUSTOM", jdbc.queryForObject("SELECT dept_scope_mode FROM ai_knowledge WHERE id=?", String.class, knowledgeId));
        Integer after = jdbc.queryForObject("SELECT COUNT(*) FROM system_operate_log WHERE type='AI_KB_PERM' AND biz_id=?",
                Integer.class, knowledgeId);
        assertEquals(before, after, "cross-tenant should not write audit");
    }

    @Test
    @Order(5)
    void versionMismatchAndRestore() {
        jdbc.update("UPDATE ai_knowledge SET indexed_perm_version = perm_version - 1 WHERE id=?", knowledgeId);
        setUser(USER_A, DEPT_A);
        assertEquals(RouteResult.RouteStatus.EXCLUDED,
                keywordService.retrieve(loadKnowledge(), "探针标记 " + runId, 5).status());
        assertEquals(RouteResult.RouteStatus.EXCLUDED,
                vectorService.retrieve(loadKnowledge(), "探针标记 " + runId, 5).status());
        // 其他有权限库（id=3）仍正常
        AiKnowledgeDO other = loadKnowledge(3L);
        assertFalse(keywordService.retrieve(other, "销售订单", 5).hits().isEmpty(), "other ALL kb should still work");
        jdbc.update("UPDATE ai_knowledge SET indexed_perm_version = perm_version WHERE id=?", knowledgeId);
        long t0 = System.currentTimeMillis();
        boolean visible = false;
        while (System.currentTimeMillis() - t0 < 5000) {
            if (!keywordService.retrieve(loadKnowledge(), "探针标记 " + runId, 5).hits().isEmpty()) { visible = true; break; }
            try { Thread.sleep(200); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        assertTrue(visible, "not visible after restore");
    }

    @Test
    @Order(6)
    void auditAndEffectChange() {
        setUser(USER_A, DEPT_A);
        permissionService.updateDeptScope(knowledgeId, 1L, "CUSTOM", List.of(DEPT_B), "probe-change");
        jdbc.update("UPDATE ai_knowledge SET indexed_perm_version = perm_version WHERE id=?", knowledgeId);
        Map<String, Object> row = jdbc.queryForMap("SELECT id,type,sub_type,biz_id,action,extra,creator,tenant_id "
                + "FROM system_operate_log WHERE type='AI_KB_PERM' AND biz_id=? ORDER BY id DESC LIMIT 1", knowledgeId);
        auditId = ((Number) row.get("id")).longValue();
        assertEquals("AI_KB_PERM", row.get("type"));
        assertEquals("UPDATE_DEPT_SCOPE", row.get("sub_type"));
        assertTrue(String.valueOf(row.get("extra")).contains("20003"));
        setUser(USER_B, DEPT_B);
        assertFalse(keywordService.retrieve(loadKnowledge(), "探针标记 " + runId, 5).hits().isEmpty(), "B should see after change");
        setUser(USER_A, DEPT_A);
        assertEquals(RouteResult.RouteStatus.EXCLUDED,
                keywordService.retrieve(loadKnowledge(), "探针标记 " + runId, 5).status(), "A should not see after change");
        // 恢复 A
        permissionService.updateDeptScope(knowledgeId, 1L, "CUSTOM", List.of(DEPT_A), "probe-restore");
        jdbc.update("UPDATE ai_knowledge SET indexed_perm_version = perm_version WHERE id=?", knowledgeId);
    }

    @AfterAll
    void tearDown() {
        try {
            if (knowledgeId != null) {
                try {
                    VectorStore store = modelService.getOrCreateVectorStore(3L, Map.of(
                            "knowledgeId", String.class, "documentId", String.class, "segmentId", String.class));
                    store.delete(List.of(String.valueOf(segmentId)));
                } catch (Exception e) {
                    System.err.println("[probe] vector cleanup failed: " + e);
                }
                jdbc.update("DELETE FROM system_user_role WHERE role_id=?", roleId);
                jdbc.update("DELETE FROM ai_chat_role WHERE id=?", roleId);
                jdbc.update("DELETE FROM ai_knowledge_segment WHERE id=?", segmentId);
                jdbc.update("DELETE FROM ai_knowledge_document WHERE id=?", documentId);
                jdbc.update("DELETE FROM ai_knowledge_dept WHERE knowledge_id=?", knowledgeId);
                jdbc.update("DELETE FROM ai_knowledge WHERE id=?", knowledgeId);
                assertEquals(0, cnt("ai_knowledge", "id", knowledgeId));
                assertEquals(0, cnt("ai_knowledge_segment", "id", segmentId));
                assertEquals(0, cnt("ai_chat_role", "id", roleId));
                System.out.println("[probe] teardown ok auditId=" + auditId + " (audit row kept by design)");
            }
        } finally {
            TenantContextHolder.clear();
        }
    }

    private AiKnowledgeDO loadKnowledge() {
        return loadKnowledge(knowledgeId);
    }

    private AiKnowledgeDO loadKnowledge(Long id) {
        Map<String, Object> m = jdbc.queryForMap("SELECT dept_scope_mode,perm_version,indexed_perm_version "
                + "FROM ai_knowledge WHERE id=?", id);
        return new AiKnowledgeDO().setId(id).setName("IT-PROBE").setEmbeddingModelId(3L)
                .setDeptScopeMode(String.valueOf(m.get("dept_scope_mode")))
                .setPermVersion(((Number) m.get("perm_version")).longValue())
                .setIndexedPermVersion(((Number) m.get("indexed_perm_version")).longValue());
    }

    private void setUser(Long userId, Long deptId) {
        TenantContextHolder.setTenantId(1L);
        LoginUser user = new LoginUser();
        user.setId(userId); user.setTenantId(1L); user.setUserType(2);
        Map<String, String> info = new HashMap<>();
        info.put("deptId", String.valueOf(deptId));
        user.setInfo(info);
        SecurityFrameworkUtils.setLoginUser(user, new MockHttpServletRequest());
    }

    private int cnt(String table, String col, Long id) {
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + col + "=?", Integer.class, id);
        return c == null ? 0 : c;
    }

    private Long insert(String sql, Object... args) {
        return jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Long>) con -> {
            try (PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
                ps.executeUpdate();
                try (java.sql.ResultSet rs = ps.getGeneratedKeys()) {
                    assertTrue(rs.next());
                    return rs.getLong(1);
                }
            }
        });
    }
}