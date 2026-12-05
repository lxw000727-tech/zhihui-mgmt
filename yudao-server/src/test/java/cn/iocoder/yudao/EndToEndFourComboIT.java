package cn.iocoder.yudao;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.framework.retrieval.MilvusNativeProperties;
import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalEngineProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeSegmentService;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentRecallRespBO;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchReqBO;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchRespBO;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.NativeMilvusRetrievalService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 续批十三 第 3 部分（裁定 A）：**端到端**四组合终验。
 *
 * <p>四组合 = {mysql, es} 关键词 × {simple, milvus} 向量，组合内走双路 → RRF → gte-rerank 取前 5。
 * <p>口径：60 道可复现 gold；任何组合未满 60/60 即停机原样回报；全程不调参。
 * <p>Milvus 向量路只读 fixture 别名（`tuopu_it_eval_read`），生产别名只读；测试结束恢复开关与别名指向。
 *
 * 默认不跑：mvn -pl yudao-server -Dtest=EndToEndFourComboIT test
 */
@Tag("integration")
@SpringBootTest(classes = cn.iocoder.yudao.server.YudaoServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"local", "integration"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EndToEndFourComboIT {

    private static final String FIXTURE_COLLECTION = "tuopu_it_eval_kb";
    private static final String FIXTURE_ALIAS = "tuopu_it_eval_read";
    private static final Path OUT = Path.of("..", "out", "overnight-work");

    @Autowired
    private AiKnowledgeSegmentService segmentService;
    @Autowired
    private RetrievalEngineProperties engineProperties;
    @Autowired
    private NativeMilvusRetrievalService nativeService;
    @Autowired
    private MilvusNativeProperties milvusProperties;
    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper mapper = new ObjectMapper();
    private List<Map<String, Object>> questions;
    private String originalMilvusAlias;

    @BeforeAll
    void setUp() throws Exception {
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
        LoginUser loginUser = new LoginUser();
        loginUser.setId(9500L); // super_admin（只读评测，绕过角色绑定，不写任何业务数据）
        loginUser.setTenantId(1L);
        loginUser.setUserType(2);
        loginUser.setInfo(new HashMap<>());
        SecurityFrameworkUtils.setLoginUser(loginUser, new MockHttpServletRequest());

        @SuppressWarnings("unchecked")
        Map<String, Object> root = mapper.readValue(Files.readString(Path.of("..", "yudao-module-ai", "src",
                "test", "resources", "ai-eval", "retrieval-questions.json")), Map.class);
        questions = (List<Map<String, Object>>) root.get("items");
        assertEquals(60, questions.size());

        // 仅在本测试内把原生服务指向 fixture 别名（生产别名不动，结束后恢复）
        originalMilvusAlias = milvusProperties.getAlias();
        assertNotEquals(FIXTURE_ALIAS, originalMilvusAlias);
        milvusProperties.setAlias(FIXTURE_ALIAS);
        System.out.println("[e2e] milvus alias overridden: " + originalMilvusAlias + " -> " + FIXTURE_ALIAS
                + " (fixture only; production alias untouched)");
    }

    @AfterAll
    void tearDown() {
        milvusProperties.setAlias(originalMilvusAlias);
        engineProperties.setKeywordBackend("mysql");
        engineProperties.setVectorBackend("simple");
        // 只清上下文（setLoginUser(null) 会 NPE）
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        System.out.println("[e2e] restored: alias=" + milvusProperties.getAlias()
                + " keyword=" + engineProperties.getKeywordBackend()
                + " vector=" + engineProperties.getVectorBackend());
    }

    @Test
    @DisplayName("端到端四组合：60 gold × 4 组合，全部必须 60/60")
    void fourCombos() throws Exception {
        List<String[]> combos = List.of(
                new String[]{"mysql", "simple"},
                new String[]{"es", "simple"},
                new String[]{"mysql", "milvus"},
                new String[]{"es", "milvus"});
        ObjectNode report = mapper.createObjectNode();
        ArrayNode combosNode = report.putArray("combos");
        boolean allFull = true;
        long snapshotBefore = prodCount();

        for (String[] combo : combos) {
            String keyword = combo[0];
            String vector = combo[1];
            engineProperties.setKeywordBackend(keyword);
            engineProperties.setVectorBackend(vector);

            ArrayNode rows = mapper.createArrayNode();
            int hit5 = 0;
            int hit20 = 0;
            List<Long> latencies = new ArrayList<>();
            for (int i = 0; i < questions.size(); i++) {
                String q = String.valueOf(questions.get(i).get("question"));
                long gold = ((Number) questions.get(i).get("expectedSegmentId")).longValue();
                long kid = jdbc.queryForObject("SELECT knowledge_id FROM ai_knowledge_segment WHERE id = ?",
                        Long.class, gold);
                AiKnowledgeSegmentSearchReqBO req = new AiKnowledgeSegmentSearchReqBO();
                req.setKnowledgeId(kid);
                req.setContent(q);
                req.setTopK(5);

                long start = System.nanoTime();
                AiKnowledgeSegmentRecallRespBO recall;
                try {
                    recall = segmentService.searchKnowledgeSegment(req);
                } catch (RuntimeException ex) {
                    ObjectNode row = mapper.createObjectNode();
                    row.put("no", i + 1);
                    row.put("error", ex.toString());
                    rows.add(row);
                    continue;
                }
                latencies.add((System.nanoTime() - start) / 1_000_000L);
                List<Long> ids = recall.getSegments().stream()
                        .map(AiKnowledgeSegmentSearchRespBO::getId).toList();
                boolean h5 = ids.subList(0, Math.min(5, ids.size())).contains(gold);
                boolean h20 = ids.contains(gold);
                if (h5) {
                    hit5++;
                }
                if (h20) {
                    hit20++;
                }
                ObjectNode row = mapper.createObjectNode();
                row.put("no", i + 1);
                row.put("gold", gold);
                row.put("hitAt5", h5);
                row.put("incomplete", recall.isIncomplete());
                row.put("ids", ids.toString());
                rows.add(row);
            }
            latencies.sort(Long::compareTo);
            ObjectNode comboNode = mapper.createObjectNode();
            comboNode.put("keyword", keyword);
            comboNode.put("vector", vector);
            comboNode.put("questions", questions.size());
            comboNode.put("hitAt5", hit5);
            comboNode.put("hitAt20", hit20);
            comboNode.put("full", hit5 == 60);
            comboNode.put("p50Ms", latencies.isEmpty() ? -1 : latencies.get(latencies.size() / 2));
            comboNode.put("p95Ms", latencies.isEmpty() ? -1
                    : latencies.get(Math.min(latencies.size() - 1, (int) (latencies.size() * 0.95))));
            comboNode.set("rows", rows);
            combosNode.add(comboNode);
            System.out.println("[e2e] combo keyword=" + keyword + " vector=" + vector
                    + " hit5=" + hit5 + "/60 hit20=" + hit20 + "/60"
                    + " p50=" + comboNode.get("p50Ms") + " p95=" + comboNode.get("p95Ms"));
            if (hit5 != 60) {
                allFull = false;
            }
        }

        report.put("snapshotBeforeProdRows", snapshotBefore);
        report.put("snapshotAfterProdRows", prodCount());
        report.put("fixtureAlias", FIXTURE_ALIAS);
        report.put("allFull", allFull);
        Files.createDirectories(OUT);
        Path out = OUT.resolve("part3-endtoend-four-combo.json");
        Files.writeString(out, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(report));
        System.out.println("[e2e] result sha256=" + sha256(out));

        assertTrue(allFull, "四组合必须全部 60/60 才可冻结基线（当前存在未满组合，已原样落盘）");
    }

    private long prodCount() {
        try {
            var r = nativeService.client().query(io.milvus.param.dml.QueryParam.newBuilder()
                    .withCollectionName(originalMilvusAlias).withExpr("id >= 0")
                    .withOutFields(List.of("id")).withLimit(1L).build());
            return r.getStatus() == 0 && r.getData() != null
                    ? new io.milvus.response.QueryResultsWrapper(r.getData()).getRowCount() : -1;
        } catch (Exception ex) {
            return -1;
        }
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