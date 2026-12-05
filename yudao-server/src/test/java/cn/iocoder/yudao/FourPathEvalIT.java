package cn.iocoder.yudao;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.framework.retrieval.MilvusNativeProperties;
import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalEngineProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KeywordRetrievalService;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.NativeMilvusRetrievalService;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalHit;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RouteResult;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.VectorRetrievalService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.*;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 续批十三 第 3 部分：60 道有 gold 题的四路终验（MySQL 关键词 / ES 关键词 / simple 向量 / Milvus 原生向量）。
 *
 * <p>口径：四路均取 top20，命中看 top5（gold 出现在前 5）；与阶段一基线（60/60）对比。
 * <p>约束：只读生产别名；Milvus 向量路使用 **fixture 别名**；三开关默认不动（仅在本测试内临时改 properties 对象）。
 *
 * 默认不跑：mvn -pl yudao-server -Dtest=FourPathEvalIT test
 */
@Tag("integration")
@SpringBootTest(classes = cn.iocoder.yudao.server.YudaoServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"local", "integration"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FourPathEvalIT {

    private static final String FIXTURE_COLLECTION = "tuopu_it_eval_kb";
    private static final String FIXTURE_ALIAS = "tuopu_it_eval_read";
    private static final int TOP_K = 20;
    private static final int HIT_AT = 5;
    private static final Path OUT = Path.of("..", "out", "overnight-work");

    @Autowired
    private KeywordRetrievalService keywordService;
    @Autowired
    private VectorRetrievalService vectorService;
    @Autowired
    private NativeMilvusRetrievalService nativeService;
    @Autowired
    private MilvusNativeProperties milvusProperties;
    @Autowired
    private RetrievalEngineProperties engineProperties;
    @Autowired
    private AiModelService modelService;
    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper mapper = new ObjectMapper();
    private List<Map<String, Object>> questions;
    private Map<Long, AiKnowledgeDO> knowledgeRows = new HashMap<>();
    private NativeMilvusRetrievalService fixtureMilvus;
    private String snapshotBefore;

    @BeforeAll
    void setUp() throws Exception {
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
        questions = jsonItems("retrieval-questions.json");
        assertEquals(60, questions.size(), "仓库内可复现 gold 题 60 道");

        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT id, dept_scope_mode, perm_version, indexed_perm_version, embedding_model_id, top_k, "
                        + "similarity_threshold FROM ai_knowledge WHERE deleted = 0")) {
            long id = ((Number) row.get("id")).longValue();
            knowledgeRows.put(id, new AiKnowledgeDO().setId(id)
                    .setDeptScopeMode(String.valueOf(row.get("dept_scope_mode")))
                    .setPermVersion(((Number) row.get("perm_version")).longValue())
                    .setIndexedPermVersion(((Number) row.get("indexed_perm_version")).longValue())
                    .setEmbeddingModelId(((Number) row.get("embedding_model_id")).longValue())
                    .setTopK(((Number) row.get("top_k")).intValue())
                    .setSimilarityThreshold(((Number) row.get("similarity_threshold")).doubleValue()));
        }

        // simple 向量路：确保 SimpleVectorStore 含 143 条（幂等 add，同 id 覆盖）
        indexSimpleStore();

        // Milvus 向量路：fixture 实例（只读 fixture 别名，绝不触摸生产别名）
        MilvusNativeProperties fixtureProps = new MilvusNativeProperties();
        fixtureProps.setHost(milvusProperties.getHost());
        fixtureProps.setPort(milvusProperties.getPort());
        fixtureProps.setCollection(FIXTURE_COLLECTION);
        fixtureProps.setAlias(FIXTURE_ALIAS);
        fixtureProps.setDimension(milvusProperties.getDimension());
        fixtureMilvus = new NativeMilvusRetrievalService();
        ReflectionTestUtils.setField(fixtureMilvus, "properties", fixtureProps);
        ReflectionTestUtils.setField(fixtureMilvus, "modelService", modelService);
        fixtureMilvus.init();
        assertTrue(fixtureMilvus.isReady());
        assertNotEquals(milvusProperties.getAlias(), fixtureProps.getAlias(), "fixture 别名不得等于生产别名");

        snapshotBefore = productionSnapshot();
        System.out.println("[four-path] snapshotBefore=" + snapshotBefore);
    }

    @Test
    @DisplayName("四路终验：60 题 × 4 路，hit@5/hit@20 与基线 60/60 对比")
    void fourPathEval() throws Exception {
        ObjectNode summary = mapper.createObjectNode();
        ArrayNode rows = mapper.createArrayNode();
        Map<String, int[]> hits = new LinkedHashMap<>();
        Map<String, List<Long>> latencies = new LinkedHashMap<>();
        for (String path : List.of("mysql_keyword", "es_keyword", "simple_vector", "milvus_vector")) {
            hits.put(path, new int[]{0, 0});
            latencies.put(path, new ArrayList<>());
        }

        for (int i = 0; i < questions.size(); i++) {
            String q = String.valueOf(questions.get(i).get("question"));
            long gold = ((Number) questions.get(i).get("expectedSegmentId")).longValue();
            long kid = jdbc.queryForObject("SELECT knowledge_id FROM ai_knowledge_segment WHERE id = ?",
                    Long.class, gold);
            AuthorizedKnowledge authorized = authorized(kid);

            ObjectNode row = mapper.createObjectNode();
            row.put("no", i + 1);
            row.put("question", q);
            row.put("gold", gold);
            row.put("knowledgeId", kid);

            // MySQL 关键词
            engineProperties.setKeywordBackend("mysql");
            row.set("mysql_keyword", evaluate("mysql_keyword", gold,
                    () -> keywordService.retrieve(authorized, q, TOP_K), hits, latencies));
            // ES 关键词
            engineProperties.setKeywordBackend("es");
            row.set("es_keyword", evaluate("es_keyword", gold,
                    () -> keywordService.retrieve(authorized, q, TOP_K), hits, latencies));
            // simple 向量
            engineProperties.setVectorBackend("simple");
            row.set("simple_vector", evaluate("simple_vector", gold,
                    () -> vectorService.retrieve(authorized, q, TOP_K), hits, latencies));
            // Milvus 原生向量（fixture 别名）
            row.set("milvus_vector", evaluate("milvus_vector", gold,
                    () -> {
                        try {
                            return RouteResult.ok(fixtureMilvus.search(authorized, q, TOP_K));
                        } catch (Exception ex) {
                            throw new IllegalStateException(ex);
                        }
                    }, hits, latencies));
            rows.add(row);
        }
        engineProperties.setKeywordBackend("mysql");
        engineProperties.setVectorBackend("simple");

        summary.set("rows", rows);
        ObjectNode totals = summary.putObject("totals");
        hits.forEach((path, arr) -> {
            ObjectNode node = totals.putObject(path);
            node.put("questions", questions.size());
            node.put("hitAt5", arr[0]);
            node.put("hitAt20", arr[1]);
            node.put("baselineHitAt5", 60);
            node.put("degraded", arr[0] < 60);
            List<Long> l = latencies.get(path);
            l.sort(Long::compareTo);
            node.put("p50Ms", l.isEmpty() ? -1 : l.get(l.size() / 2));
            node.put("p95Ms", l.isEmpty() ? -1 : l.get(Math.min(l.size() - 1, (int) (l.size() * 0.95))));
        });
        summary.put("snapshotBefore", snapshotBefore);
        summary.put("snapshotAfter", productionSnapshot());
        summary.put("fixtureAlias", FIXTURE_ALIAS);
        summary.put("fixtureCollection", FIXTURE_COLLECTION);

        Files.createDirectories(OUT);
        Path out = OUT.resolve("part3-four-path-eval.json");
        Files.writeString(out, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(summary));
        System.out.println("[four-path] totals=" + totals);
        System.out.println("[four-path] sha256=" + sha256(out));

        for (String path : List.of("mysql_keyword", "es_keyword", "simple_vector", "milvus_vector")) {
            assertEquals(60, hits.get(path)[0], path + " hit@5 不得劣于基线 60/60");
        }
    }

    // ========== helpers ==========

    private ObjectNode evaluate(String path, long gold, HitSupplier supplier,
                                Map<String, int[]> hits, Map<String, List<Long>> latencies) {
        long start = System.nanoTime();
        List<RetrievalHit> result;
        try {
            result = supplier.get().hits();
        } catch (RuntimeException ex) {
            ObjectNode node = mapper.createObjectNode();
            node.put("error", ex.toString());
            node.put("hitAt5", false);
            return node;
        }
        long elapsed = (System.nanoTime() - start) / 1_000_000L;
        latencies.get(path).add(elapsed);
        List<Long> ids = result.stream().map(RetrievalHit::segmentId).toList();
        boolean hit5 = ids.subList(0, Math.min(HIT_AT, ids.size())).contains(gold);
        boolean hit20 = ids.contains(gold);
        if (hit5) {
            hits.get(path)[0]++;
        }
        if (hit20) {
            hits.get(path)[1]++;
        }
        ObjectNode node = mapper.createObjectNode();
        node.put("hitAt5", hit5);
        node.put("hitAt20", hit20);
        node.put("latencyMs", elapsed);
        node.put("topIds", ids.toString());
        return node;
    }

    private AuthorizedKnowledge authorized(long knowledgeId) {
        AiKnowledgeDO knowledge = knowledgeRows.get(knowledgeId);
        assertNotNull(knowledge, "知识库不存在：" + knowledgeId);
        boolean all = "ALL".equalsIgnoreCase(knowledge.getDeptScopeMode());
        Set<Long> depts = all ? Set.of() : new LinkedHashSet<>(
                jdbc.queryForList("SELECT dept_id FROM ai_knowledge_dept WHERE knowledge_id = ? AND deleted = 0",
                        Long.class, knowledgeId));
        return new AuthorizedKnowledge(knowledge, new KnowledgeFilter(1L, knowledgeId, depts, all,
                knowledge.getPermVersion()));
    }

    private void indexSimpleStore() {
        VectorStore store = modelService.getOrCreateVectorStore(3L, Map.of(
                "knowledgeId", String.class, "documentId", String.class, "segmentId", String.class));
        List<Document> documents = new ArrayList<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT id, knowledge_id, document_id, content FROM ai_knowledge_segment "
                        + "WHERE tenant_id = 1 AND deleted = 0 AND status = 0 ORDER BY id")) {
            long id = ((Number) row.get("id")).longValue();
            Map<String, Object> meta = new HashMap<>();
            meta.put("knowledgeId", String.valueOf(((Number) row.get("knowledge_id")).longValue()));
            meta.put("documentId", String.valueOf(((Number) row.get("document_id")).longValue()));
            meta.put("segmentId", String.valueOf(id));
            documents.add(new Document(String.valueOf(id), String.valueOf(row.get("content")), meta));
        }
        assertEquals(143, documents.size());
        store.add(documents);
        System.out.println("[four-path] simple store indexed docs=" + documents.size());
    }

    private String productionSnapshot() throws Exception {
        var client = nativeService.client();
        String aliasTarget = null;
        var collections = client.showCollections(
                io.milvus.param.collection.ShowCollectionsParam.newBuilder().build())
                .getData().getCollectionNamesList();
        for (String name : collections) {
            var desc = client.describeCollection(io.milvus.param.collection.DescribeCollectionParam.newBuilder()
                    .withCollectionName(name).build());
            if (desc.getStatus() == 0 && desc.getData() != null
                    && desc.getData().getAliasesList().contains(milvusProperties.getAlias())) {
                aliasTarget = name;
                break;
            }
        }
        long prodRows = -1;
        try {
            var q = client.query(io.milvus.param.dml.QueryParam.newBuilder()
                    .withCollectionName(milvusProperties.getAlias()).withExpr("id >= 0")
                    .withOutFields(List.of("id")).withLimit(1L).build());
            prodRows = q.getStatus() == 0 && q.getData() != null
                    ? new io.milvus.response.QueryResultsWrapper(q.getData()).getRowCount() : -1;
        } catch (Exception ignored) {
        }
        String configHash = sha256Bytes(Files.readAllBytes(OUT.resolve("selection-freeze.json")));
        ObjectNode node = mapper.createObjectNode();
        node.put("alias", milvusProperties.getAlias());
        node.put("aliasTarget", aliasTarget);
        node.put("prodRowsSampled", prodRows);
        node.put("configHash", configHash);
        return mapper.writeValueAsString(node);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> jsonItems(String file) throws Exception {
        Path path = Path.of("..", "yudao-module-ai", "src", "test", "resources", "ai-eval", file);
        Map<String, Object> root = mapper.readValue(Files.readString(path), Map.class);
        return (List<Map<String, Object>>) root.get("items");
    }

    static String sha256(Path path) throws Exception {
        return sha256Bytes(Files.readAllBytes(path));
    }

    static String sha256Bytes(byte[] bytes) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest(bytes)) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    @FunctionalInterface
    interface HitSupplier {
        RouteResult get();
    }

    /** 供编译期引用（RouteResult 在 ai 模块） */
    private static final class RouteResultHolder {
        private RouteResultHolder() {
        }
    }
}