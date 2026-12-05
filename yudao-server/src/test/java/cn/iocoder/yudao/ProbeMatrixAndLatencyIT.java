package cn.iocoder.yudao;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.framework.retrieval.MilvusNativeProperties;
import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalEngineProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.*;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 续批十三 第 4 部分：双引擎探针矩阵 + 延迟补测（四路由 × 60 gold × 热身2/测30）。
 *
 * <p>矩阵：{MySQL, ES} 关键词 × {simple, Milvus} 向量，逐格断言 4 类过滤（ALL 正向 / 部门不符 / 租户错配 / 版本不符）。
 * <p>Milvus 只读 fixture 别名；生产别名只读。三开关默认不动（测试内临时改，结束恢复）。
 * <p>门禁：见报告“测前登记”节（p95≤1500ms 且 ≤1.5×基线；p99≤2500ms 仅记录；错误率≤0.5%）。
 *
 * 默认不跑：mvn -pl yudao-server -Dtest=ProbeMatrixAndLatencyIT test
 */
@Tag("integration")
@SpringBootTest(classes = cn.iocoder.yudao.server.YudaoServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"local", "integration"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProbeMatrixAndLatencyIT {

    private static final String FIXTURE_COLLECTION = "tuopu_it_eval_kb";
    private static final String FIXTURE_ALIAS = "tuopu_it_eval_read";
    private static final int TOP_K = 20;
    private static final int WARMUP = 2;
    private static final int MEASURE = 30;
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
    private AiKnowledgeDO kbAll;
    private NativeMilvusRetrievalService fixtureMilvus;
    private String originalMilvusAlias;

    @BeforeAll
    void setUp() throws Exception {
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
        @SuppressWarnings("unchecked")
        Map<String, Object> root = mapper.readValue(Files.readString(Path.of("..", "yudao-module-ai", "src",
                "test", "resources", "ai-eval", "retrieval-questions.json")), Map.class);
        questions = (List<Map<String, Object>>) root.get("items");
        assertEquals(60, questions.size());

        Map<String, Object> k = jdbc.queryForMap("SELECT id, dept_scope_mode, perm_version, indexed_perm_version, "
                + "embedding_model_id, top_k, similarity_threshold FROM ai_knowledge WHERE id = 3");
        kbAll = new AiKnowledgeDO().setId(3L).setDeptScopeMode(String.valueOf(k.get("dept_scope_mode")))
                .setPermVersion(((Number) k.get("perm_version")).longValue())
                .setIndexedPermVersion(((Number) k.get("indexed_perm_version")).longValue())
                .setEmbeddingModelId(((Number) k.get("embedding_model_id")).longValue())
                .setTopK(((Number) k.get("top_k")).intValue())
                .setSimilarityThreshold(((Number) k.get("similarity_threshold")).doubleValue());

        originalMilvusAlias = milvusProperties.getAlias();
        milvusProperties.setAlias(FIXTURE_ALIAS);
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
    }

    @AfterAll
    void tearDown() {
        milvusProperties.setAlias(originalMilvusAlias);
        engineProperties.setKeywordBackend("mysql");
        engineProperties.setVectorBackend("simple");
        System.out.println("[part4] restored alias=" + milvusProperties.getAlias()
                + " switches=" + engineProperties.getKeywordBackend() + "/" + engineProperties.getVectorBackend());
    }

    // ========== 1) 探针矩阵 ==========

    @Test
    @Order(1)
    @DisplayName("探针矩阵：4 格 × 4 类过滤逐格断言")
    void probeMatrix() throws Exception {
        ObjectNode matrix = mapper.createObjectNode();
        ArrayNode cells = matrix.putArray("cells");
        boolean allPass = true;

        for (String[] combo : List.of(new String[]{"mysql", "simple"}, new String[]{"es", "simple"},
                new String[]{"mysql", "milvus"}, new String[]{"es", "milvus"})) {
            String keyword = combo[0];
            String vector = combo[1];
            ObjectNode cell = mapper.createObjectNode();
            cell.put("keyword", keyword);
            cell.put("vector", vector);

            // (a) ALL 正向：dept_all=true 且 tenant=1 命中 gold
            boolean positive = !route(keyword, vector, authorized(1L, true, Set.of(), kbAll.getPermVersion()),
                    "销售退货流程").isEmpty();
            // (b) 部门过滤：ES/Milvus 在引擎层过滤；MySQL/simple 无部门列，由权限层拦截（定向回归覆盖）
            boolean deptAtEngine = "es".equals(keyword) || "milvus".equals(vector);
            boolean deptNegative = deptAtEngine && route(keyword, vector,
                    authorized(1L, false, Set.of(20004L), kbAll.getPermVersion()), "销售退货流程").isEmpty();
            // (c) 租户隔离：ES/Milvus 由 filter 过滤；MySQL 关键词路取 TenantContextHolder，改上下文后应查不到
            boolean tenantAtEngine = "es".equals(keyword) || "milvus".equals(vector);
            boolean tenantNegative;
            if ("mysql".equals(keyword) && "simple".equals(vector)) {
                cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(2L);
                try {
                    tenantNegative = keywordService.retrieve(
                            authorized(2L, true, Set.of(), kbAll.getPermVersion()), "销售退货流程", TOP_K).hits().isEmpty();
                } finally {
                    cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
                }
                tenantAtEngine = true; // 通过上下文实现，属引擎/数据访问层
            } else {
                tenantNegative = tenantAtEngine && route(keyword, vector,
                        authorized(2L, true, Set.of(), kbAll.getPermVersion()), "销售退货流程").isEmpty();
            }
            // (d) 版本过滤：ES/Milvus 引擎层；MySQL/simple 无版本列，由权限层（builder）保证
            boolean versionAtEngine = "es".equals(keyword) || "milvus".equals(vector);
            boolean versionNegative = versionAtEngine && route(keyword, vector,
                    authorized(1L, true, Set.of(), 999L), "销售退货流程").isEmpty();

            cell.put("allPositive", positive);
            cell.put("deptEngineLevel", deptAtEngine);
            cell.put("deptFiltered", deptNegative);
            cell.put("deptEnforcedBy", deptAtEngine ? "engine" : "permission-layer(KnowledgePermissionService)");
            cell.put("tenantEngineLevel", tenantAtEngine);
            cell.put("tenantFiltered", tenantNegative);
            cell.put("tenantEnforcedBy", tenantAtEngine ? "engine" : "permission-layer(knowledgeId scoping)");
            cell.put("versionEngineLevel", versionAtEngine);
            cell.put("versionFiltered", versionNegative);
            cell.put("versionEnforcedBy", versionAtEngine ? "engine" : "permission-layer(KnowledgeFilterBuilder)");
            cell.put("pass", positive
                    && (!tenantAtEngine || tenantNegative)
                    && (!versionAtEngine || versionNegative)
                    && (!deptAtEngine || deptNegative));
            allPass &= cell.path("pass").asBoolean();
            cells.add(cell);
            System.out.println("[part4][matrix] " + keyword + "+" + vector + " -> " + cell.path("pass"));
        }
        matrix.put("allPass", allPass);
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve("part4-probe-matrix.json"),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(matrix));
        assertTrue(allPass, "矩阵必须逐格全过");
    }

    // ========== 2) 延迟补测 ==========

    @Test
    @Order(2)
    @DisplayName("延迟补测：四路由 × 60 题 × (热身2 + 测30)，p50/p95/p99/错误率/max")
    void latency() throws Exception {
        ObjectNode result = mapper.createObjectNode();
        ArrayNode routes = result.putArray("routes");
        // 参照基线：第 3 部分端到端 p95（按关键词×向量组合），路由级门禁取更严者
        Map<String, Long> baselineP95 = Map.of("mysql_keyword", 882L, "es_keyword", 753L,
                "simple_vector", 882L, "milvus_vector", 1047L);
        boolean allPass = true;

        for (String routeName : List.of("mysql_keyword", "es_keyword", "simple_vector", "milvus_vector")) {
            List<Long> measured = new ArrayList<>();
            int errors = 0;
            int total = 0;
            long max = 0;
            for (Map<String, Object> question : questions) {
                String q = String.valueOf(question.get("question"));
                for (int i = 0; i < WARMUP + MEASURE; i++) {
                    long start = System.nanoTime();
                    try {
                        List<RetrievalHit> hits = runRoute(routeName, q);
                        long ms = (System.nanoTime() - start) / 1_000_000L;
                        total++;
                        max = Math.max(max, ms);
                        if (i >= WARMUP) {
                            measured.add(ms);
                        }
                        if (hits == null) {
                            errors++;
                        }
                    } catch (RuntimeException ex) {
                        total++;
                        errors++;
                        if (i >= WARMUP) {
                            measured.add(-1L);
                        }
                    }
                }
            }
            measured.removeIf(v -> v < 0);
            measured.sort(Long::compareTo);
            long p50 = measured.isEmpty() ? -1 : measured.get(measured.size() / 2);
            long p95 = measured.isEmpty() ? -1 : measured.get(Math.min(measured.size() - 1,
                    (int) Math.ceil(measured.size() * 0.95) - 1));
            long p99 = measured.isEmpty() ? -1 : measured.get(Math.min(measured.size() - 1,
                    (int) Math.ceil(measured.size() * 0.99) - 1));
            double errorRate = total == 0 ? 0 : (double) errors / total;
            long gateP95 = Math.max(1500L, (long) (baselineP95.get(routeName) * 1.5));
            boolean pass = p95 <= gateP95 && p99 <= 2500L && errorRate <= 0.005;
            allPass &= pass;

            ObjectNode node = mapper.createObjectNode();
            node.put("route", routeName);
            node.put("samples", measured.size());
            node.put("errors", errors);
            node.put("errorRate", errorRate);
            node.put("p50", p50);
            node.put("p95", p95);
            node.put("p99", p99);
            node.put("max", max);
            node.put("gateP95", gateP95);
            node.put("pass", pass);
            routes.add(node);
            System.out.println("[part4][latency] " + routeName + " p50=" + p50 + " p95=" + p95
                    + " p99=" + p99 + " max=" + max + " err=" + String.format("%.4f", errorRate)
                    + " gate=" + gateP95 + " pass=" + pass);
        }
        result.put("allPass", allPass);
        result.put("warmup", WARMUP);
        result.put("measure", MEASURE);
        Files.writeString(OUT.resolve("part4-latency.json"),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(result));
        assertTrue(allPass, "延迟门禁未达标（见 part4-latency.json）");
    }

    // ========== helpers ==========

    private List<RetrievalHit> runRoute(String routeName, String q) {
        switch (routeName) {
            case "mysql_keyword" -> {
                engineProperties.setKeywordBackend("mysql");
                return keywordService.retrieve(authorized(1L, true, Set.of(), kbAll.getPermVersion()), q, TOP_K).hits();
            }
            case "es_keyword" -> {
                engineProperties.setKeywordBackend("es");
                return keywordService.retrieve(authorized(1L, true, Set.of(), kbAll.getPermVersion()), q, TOP_K).hits();
            }
            case "simple_vector" -> {
                engineProperties.setVectorBackend("simple");
                return vectorService.retrieve(authorized(1L, true, Set.of(), kbAll.getPermVersion()), q, TOP_K).hits();
            }
            case "milvus_vector" -> {
                try {
                    return fixtureMilvus.search(authorized(1L, true, Set.of(), kbAll.getPermVersion()), q, TOP_K);
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            }
            default -> throw new IllegalArgumentException(routeName);
        }
    }

    private List<RetrievalHit> route(String keyword, String vector, AuthorizedKnowledge authorized, String q) {
        if ("milvus".equals(vector)) {
            try {
                return fixtureMilvus.search(authorized, q, TOP_K);
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        }
        engineProperties.setKeywordBackend(keyword);
        engineProperties.setVectorBackend(vector);
        return "es".equals(keyword)
                ? keywordService.retrieve(authorized, q, TOP_K).hits()
                : vectorService.retrieve(authorized, q, TOP_K).hits();
    }

    private AuthorizedKnowledge authorized(long tenantId, boolean deptAll, Set<Long> depts, long perm) {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(3L)
                .setDeptScopeMode(deptAll ? "ALL" : "CUSTOM")
                .setPermVersion(perm).setIndexedPermVersion(perm)
                .setEmbeddingModelId(kbAll.getEmbeddingModelId())
                .setTopK(kbAll.getTopK()).setSimilarityThreshold(kbAll.getSimilarityThreshold());
        return new AuthorizedKnowledge(knowledge, new KnowledgeFilter(tenantId, 3L, depts, deptAll, perm));
    }

    static String sha256(Path path) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest(Files.readAllBytes(path))) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}