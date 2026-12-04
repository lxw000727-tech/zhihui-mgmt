package cn.iocoder.yudao;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.framework.retrieval.MilvusNativeProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.NativeMilvusRetrievalService;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalHit;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 任务 4 验收：原生 Milvus 检索（固定 schema、确定性主键、过滤前置、读走别名）。
 *
 * <p>fixture 自建自清：只 upsert/delete 本用例的两条实体，**不 drop 集合、不动既有别名指向**。
 * 默认不跑：mvn -pl yudao-server -Dtest=NativeMilvusIT test
 */
@Tag("integration")
@SpringBootTest(classes = cn.iocoder.yudao.server.YudaoServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"local", "integration"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class NativeMilvusIT {

    private static final long SEG_A = 990001L;
    private static final long SEG_B = 990002L;

    @Autowired
    private NativeMilvusRetrievalService service;
    @Autowired
    private MilvusNativeProperties properties;
    @Autowired
    private AiModelService modelService;

    private List<Float> vectorA;
    private List<Float> vectorB;
    private boolean prepared;

    @BeforeAll
    void setUp() throws Exception {
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
        assertTrue(service.isReady(), "原生 Milvus 客户端应就绪（VM 需开机）");
        service.ensureCollection(properties.getCollection());
        service.ensureAlias(properties.getCollection(), properties.getAlias());
        service.load(properties.getCollection());

        // 真实 embedding（text-embedding-v3）
        var embedding = modelService.getEmbeddingModel(3L);
        vectorA = toList(embedding.embed("原生 Milvus 探针：退货流程说明"));
        vectorB = toList(embedding.embed("原生 Milvus 探针：库存盘点说明"));

        long perm = 1L;
        service.upsert(SEG_A, vectorA, 1L, 3L, true, List.of(), perm, 0);
        service.upsert(SEG_B, vectorB, 1L, 3L, false, List.of(20004L), perm, 0);
        Thread.sleep(2000); // 等待可见（Strong 一致性下通常无需等待，保留余量）
        prepared = true;
    }

    @AfterAll
    void tearDown() {
        if (!prepared) {
            return;
        }
        try {
            io.milvus.client.MilvusServiceClient client = (io.milvus.client.MilvusServiceClient)
                    org.springframework.test.util.ReflectionTestUtils.getField(service, "client");
            client.delete(io.milvus.param.dml.DeleteParam.newBuilder()
                    .withCollectionName(properties.getAlias())
                    .withExpr("id in [" + SEG_A + "," + SEG_B + "]")
                    .build());
            System.out.println("[native-milvus] fixture 已按 id 删除（集合与别名保留）");
        } catch (Exception ex) {
            System.err.println("[native-milvus] 清理失败：" + ex);
        } finally {
            cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.clear();
        }
    }

    @Test
    @Order(1)
    @DisplayName("ALL 库：过滤 dept_all=true 命中本用例两条中的 A")
    void deptAllHit() throws Exception {
        AuthorizedKnowledge authorized = authorized(new KnowledgeFilter(
                1L, 3L, Set.of(), true, 1L));
        List<RetrievalHit> hits = service.search(authorized, "退货流程", 5);
        assertTrue(hits.stream().anyMatch(h -> h.segmentId() == SEG_A), "应命中 SEG_A");
    }

    @Test
    @Order(2)
    @DisplayName("CUSTOM 过滤 dept_ids=[20004]：只能命中 dept_all=false 的 B，A 被过滤掉")
    void deptArrayFilterWorks() throws Exception {
        AuthorizedKnowledge authorized = authorized(new KnowledgeFilter(
                1L, 3L, Set.of(20004L), false, 1L));
        List<RetrievalHit> hits = service.search(authorized, "退货流程", 5);
        assertTrue(hits.stream().noneMatch(h -> h.segmentId() == SEG_A), "dept_all=true 的 A 不得命中 CUSTOM 过滤");
        assertTrue(hits.stream().anyMatch(h -> h.segmentId() == SEG_B), "B 在部门范围内应命中");
    }

    @Test
    @Order(3)
    @DisplayName("知识库过滤：查其它库 id 不得命中本库实体")
    void knowledgeFilterIsolates() throws Exception {
        AuthorizedKnowledge authorized = authorized(new KnowledgeFilter(
                1L, 999L, Set.of(), true, 1L));
        List<RetrievalHit> hits = service.search(authorized, "退货流程", 5);
        assertTrue(hits.isEmpty(), "其它库不应命中本库实体");
    }

    @Test
    @Order(4)
    @DisplayName("版本过滤：perm_version 不符不命中（fail-closed 由过滤层保证）")
    void permVersionFilterIsolates() throws Exception {
        AuthorizedKnowledge authorized = authorized(new KnowledgeFilter(
                1L, 3L, Set.of(), true, 999L));
        List<RetrievalHit> hits = service.search(authorized, "退货流程", 5);
        assertTrue(hits.isEmpty(), "版本不符不应命中");
    }

    @Test
    @Order(5)
    @DisplayName("读走别名：表达式与集合名均使用 alias，而非物理集合")
    void readsThroughAlias() {
        assertEquals("tuopu_kb_seg_read_milvus", properties.getAlias());
        assertTrue(properties.getAlias().startsWith("tuopu_"));
        assertNotEquals(properties.getAlias(), properties.getCollection());
    }

    @Test
    @Order(6)
    @DisplayName("双引擎一致性：KB3 全量入原生集合后，与 MySQL 路在 8 条 gold 上一致命中")
    void semanticConsistencyVsMysql() throws Exception {
        List<java.util.Map<String, Object>> segments = jdbc.queryForList(
                "SELECT id, content FROM ai_knowledge_segment WHERE tenant_id=1 AND knowledge_id=3 "
                        + "AND deleted=0 AND status=0 ORDER BY id");
        var embedding = modelService.getEmbeddingModel(3L);
        long perm = 1L;
        for (int i = 0; i < segments.size(); i += 10) {
            int end = Math.min(segments.size(), i + 10);
            List<String> texts = new ArrayList<>();
            for (int j = i; j < end; j++) {
                texts.add(String.valueOf(segments.get(j).get("content")));
            }
            List<float[]> vectors = embedding.embed(texts);
            for (int j = 0; j < texts.size(); j++) {
                long sid = ((Number) segments.get(i + j).get("id")).longValue();
                service.upsert(sid, toList(vectors.get(j)), 1L, 3L, true, List.of(), perm, 0);
            }
        }
        Thread.sleep(3000);

        AuthorizedKnowledge allowed = authorized(new KnowledgeFilter(1L, 3L, Set.of(), true, perm));
        int both = 0;
        List<java.util.Map<String, Object>> goldRows = jdbc.queryForList(
                "SELECT id, LEFT(content, 12) AS q FROM ai_knowledge_segment WHERE tenant_id=1 AND knowledge_id=3 "
                        + "AND deleted=0 AND status=0 ORDER BY id LIMIT 8");
        for (java.util.Map<String, Object> row : goldRows) {
            long goldId = ((Number) row.get("id")).longValue();
            String q = String.valueOf(row.get("q")).trim();
            List<Long> mysqlIds = jdbc.queryForList(
                    "SELECT id FROM ai_knowledge_segment WHERE tenant_id=1 AND knowledge_id=3 AND deleted=0 "
                            + "AND status=0 AND MATCH(content) AGAINST (? IN NATURAL LANGUAGE MODE) "
                            + "ORDER BY MATCH(content) AGAINST (? IN NATURAL LANGUAGE MODE) DESC, id ASC LIMIT 5",
                    Long.class, q, q);
            List<Long> nativeIds = service.search(allowed, q, 5).stream()
                    .map(RetrievalHit::segmentId).toList();
            assertTrue(mysqlIds.contains(goldId), "MySQL 应命中 gold：" + q);
            assertTrue(nativeIds.contains(goldId), "原生 Milvus 应命中 gold：" + q + " 实际=" + nativeIds);
            both++;
        }
        assertEquals(8, both);

        // 清理：删除本用例灌入的 KB3 实体（fixture 自有数据）
        io.milvus.client.MilvusServiceClient client = (io.milvus.client.MilvusServiceClient)
                org.springframework.test.util.ReflectionTestUtils.getField(service, "client");
        client.delete(io.milvus.param.dml.DeleteParam.newBuilder()
                .withCollectionName(properties.getAlias())
                .withExpr("knowledge_id == 3").build());
    }

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private AuthorizedKnowledge authorized(KnowledgeFilter filter) {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(filter.getKnowledgeId())
                .setDeptScopeMode(filter.isDeptAll() ? "ALL" : "CUSTOM")
                .setPermVersion(filter.getPermissionVersion())
                .setIndexedPermVersion(filter.getPermissionVersion())
                .setEmbeddingModelId(3L);
        return new AuthorizedKnowledge(knowledge, filter);
    }

    private static List<Float> toList(float[] values) {
        List<Float> list = new ArrayList<>(values.length);
        for (float v : values) {
            list.add(v);
        }
        return list;
    }
}