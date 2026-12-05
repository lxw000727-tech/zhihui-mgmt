package cn.iocoder.yudao;

import cn.iocoder.yudao.module.ai.framework.retrieval.MilvusNativeProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.NativeMilvusRetrievalService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.milvus.client.MilvusServiceClient;
import io.milvus.param.R;
import io.milvus.param.alias.CreateAliasParam;
import io.milvus.param.alias.DropAliasParam;
import io.milvus.param.collection.*;
import io.milvus.param.dml.InsertParam;
import io.milvus.param.dml.QueryParam;
import io.milvus.param.dml.UpsertParam;
import io.milvus.param.index.DescribeIndexParam;
import io.milvus.response.QueryResultsWrapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 续批十三 第 3/4 部分数据预备：把 143 条 KB 分段灌入 **fixture 集合**（tuopu_it_ 前缀）并建 fixture 别名。
 *
 * <p>硬约束：**生产集合零写入**（只读 describe/query/count）；fixture 集合、别名自建自登记，收口后清理。
 * <p>效度条件：schema/索引/metric 与生产集合逐项 diff 一致；143 条带全标量元数据；embedding 用 text-embedding-v3；
 * load 至 Loaded 并做 STRONG 已知 query 抽查；启动日志打印实际 alias 并断言无 fallback。
 *
 * 默认不跑：mvn -pl yudao-server -Dtest=MilvusFixturePrepIT test
 */
@Tag("integration")
@SpringBootTest(classes = cn.iocoder.yudao.server.YudaoServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"local", "integration"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MilvusFixturePrepIT {

    private static final String PROD_COLLECTION = "tuopu_kb_seg_native_v1";
    private static final String FIXTURE_COLLECTION = "tuopu_it_eval_kb";
    private static final String FIXTURE_ALIAS = "tuopu_it_eval_read";
    private static final Path OUT = Path.of("out", "overnight-work");

    @Autowired
    private NativeMilvusRetrievalService nativeService;
    @Autowired
    private MilvusNativeProperties properties;
    @Autowired
    private AiModelService modelService;
    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper mapper = new ObjectMapper();
    private ObjectNode report = mapper.createObjectNode();
    private long prodRowsBefore;

    @BeforeAll
    void setUp() throws Exception {
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
        assertTrue(nativeService.isReady(), "Milvus 应就绪（VM 开机）");
        prodRowsBefore = rowCount(PROD_COLLECTION);
        report.put("prodCollection", PROD_COLLECTION);
        report.put("fixtureCollection", FIXTURE_COLLECTION);
        report.put("fixtureAlias", FIXTURE_ALIAS);
        report.put("prodRowsBefore", prodRowsBefore);
        System.out.println("[fixture-prep] effective alias=" + FIXTURE_ALIAS
                + " productionAlias=" + properties.getAlias() + " (production NOT written)");
        assertNotEquals(properties.getAlias(), FIXTURE_ALIAS, "fixture 别名不得等于生产别名");
    }

    @Test
    @Order(1)
    @DisplayName("1) 采集生产集 schema/索引，并建同构 fixture 集合（只读生产）")
    void createFixtureCollection() throws Exception {
        MilvusServiceClient client = nativeService.client();
        ObjectNode prod = describe(PROD_COLLECTION);
        report.set("prodSchema", prod);
        System.out.println("[fixture-prep] prod schema fields=" + prod.path("fields"));

        if (Boolean.TRUE.equals(client.hasCollection(HasCollectionParam.newBuilder()
                .withCollectionName(FIXTURE_COLLECTION).build()).getData())) {
            // fixture 已存在：清空其数据（fixture 自有），保留结构
            client.delete(io.milvus.param.dml.DeleteParam.newBuilder()
                    .withCollectionName(FIXTURE_COLLECTION).withExpr("tenant_id >= 0").build());
        } else {
            nativeService.ensureCollection(FIXTURE_COLLECTION);
        }
        ObjectNode fixture = describe(FIXTURE_COLLECTION);
        report.set("fixtureSchema", fixture);
        System.out.println("[fixture-prep] fixture schema fields=" + fixture.path("fields"));
    }

    @Test
    @Order(2)
    @DisplayName("2) schema/索引/metric 与生产集合逐项 diff，必须零差异")
    void schemaDiffIsEmpty() throws Exception {
        ObjectNode diff = mapper.createObjectNode();
        var prodFields = report.path("prodSchema").path("fields");
        var fixtureFields = report.path("fixtureSchema").path("fields");
        diff.put("fieldsEqual", prodFields.equals(fixtureFields));
        diff.put("prodIndex", report.path("prodSchema").path("index").asText());
        diff.put("fixtureIndex", report.path("fixtureSchema").path("index").asText());
        diff.put("indexEqual", report.path("prodSchema").path("index").asText()
                .equals(report.path("fixtureSchema").path("index").asText()));
        diff.put("diffDetail", prodFields.equals(fixtureFields) ? "无" : "字段序列不一致：" + prodFields + " vs " + fixtureFields);
        report.set("schemaDiff", diff);
        assertTrue(diff.path("fieldsEqual").asBoolean(), "schema 必须与生产一致：" + diff.path("diffDetail"));
        assertTrue(diff.path("indexEqual").asBoolean(), "索引类型/metric 必须与生产一致");
    }

    @Test
    @Order(3)
    @DisplayName("3) 灌入 143 条全标量分段（text-embedding-v3），并校验计数与字段完整性")
    void backfillAllSegments() throws Exception {
        MilvusServiceClient client = nativeService.client();
        List<Map<String, Object>> segments = jdbc.queryForList(
                "SELECT s.id, s.tenant_id, s.knowledge_id, s.document_id, s.status, s.content, "
                        + "k.dept_scope_mode, k.perm_version FROM ai_knowledge_segment s "
                        + "JOIN ai_knowledge k ON k.id = s.knowledge_id AND k.deleted = 0 "
                        + "WHERE s.tenant_id = 1 AND s.deleted = 0 AND s.status = 0 ORDER BY s.id");
        assertEquals(143, segments.size(), "源库应有 143 条可检索分段");

        Map<Long, List<Long>> deptsByKb = new HashMap<>();
        for (Map<String, Object> row : segments) {
            long kid = ((Number) row.get("knowledge_id")).longValue();
            deptsByKb.computeIfAbsent(kid, k -> "ALL".equalsIgnoreCase(String.valueOf(row.get("dept_scope_mode")))
                    ? List.of()
                    : jdbc.queryForList("SELECT dept_id FROM ai_knowledge_dept WHERE knowledge_id = ? AND deleted = 0",
                    Long.class, k));
        }

        var embedding = modelService.getEmbeddingModel(3L);
        int upserted = 0;
        ArrayNode batches = mapper.createArrayNode();
        ObjectNode vectorCache = mapper.createObjectNode();
        for (int i = 0; i < segments.size(); i += 5) {
            int end = Math.min(segments.size(), i + 5);
            List<String> texts = new ArrayList<>();
            for (int j = i; j < end; j++) {
                texts.add(String.valueOf(segments.get(j).get("content")));
            }
            List<float[]> vectors = embedWithRetry(embedding, texts);
            ObjectNode batch = mapper.createObjectNode();
            batch.put("from", i);
            batch.put("to", end - 1);
            batch.put("size", texts.size());
            batches.add(batch);
            for (int j = 0; j < texts.size(); j++) {
                Map<String, Object> row = segments.get(i + j);
                long id = ((Number) row.get("id")).longValue();
                long kid = ((Number) row.get("knowledge_id")).longValue();
                boolean deptAll = "ALL".equalsIgnoreCase(String.valueOf(row.get("dept_scope_mode")));
                List<InsertParam.Field> fields = new ArrayList<>();
                fields.add(new InsertParam.Field("id", List.of(id)));
                fields.add(new InsertParam.Field("vector", List.of(toList(vectors.get(j)))));
                fields.add(new InsertParam.Field("tenant_id", List.of(((Number) row.get("tenant_id")).longValue())));
                fields.add(new InsertParam.Field("knowledge_id", List.of(kid)));
                fields.add(new InsertParam.Field("dept_all", List.of(deptAll)));
                fields.add(new InsertParam.Field("dept_ids", List.of(deptsByKb.get(kid))));
                fields.add(new InsertParam.Field("perm_version", List.of(((Number) row.get("perm_version")).longValue())));
                fields.add(new InsertParam.Field("status", List.of(((Number) row.get("status")).longValue())));
                R<?> r = client.upsert(UpsertParam.newBuilder()
                        .withCollectionName(FIXTURE_COLLECTION).withFields(fields).build());
                if (r.getStatus() != 0) {
                    throw new IllegalStateException("upsert 失败 id=" + id + " status=" + r.getStatus());
                }
                vectorCache.set(String.valueOf(id), mapper.valueToTree(vectors.get(j)));
                upserted++;
            }
        }
        assertEquals(143, upserted);
        report.set("embeddingBatches", batches);
        report.put("embeddingBatchCount", batches.size());
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve("fixture-vectors.json"),
                mapper.writeValueAsString(vectorCache));
        System.out.println("[fixture-prep] embedding batches=" + batches.size() + " cache ids=" + vectorCache.size());
        client.flush(FlushParam.newBuilder().withCollectionNames(List.of(FIXTURE_COLLECTION)).build());
        report.put("upserted", upserted);

        // 字段完整性抽查：查询要求集合已加载，先 load
        nativeService.load(FIXTURE_COLLECTION);
        var sample = client.query(QueryParam.newBuilder().withCollectionName(FIXTURE_COLLECTION)
                .withExpr("id >= 0").withOutFields(List.of("id", "tenant_id", "knowledge_id",
                        "dept_all", "dept_ids", "perm_version", "status"))
                .withLimit(5L).build());
        long rows = sample.getStatus() == 0 && sample.getData() != null
                ? new QueryResultsWrapper(sample.getData()).getRowCount() : -1;
        System.out.println("[fixture-prep][sample] status=" + sample.getStatus()
                + " msg=" + (sample.getException() == null ? "-" : sample.getException())
                + " rows=" + rows);
        assertEquals(5, rows, "抽查 5 条应可读 status=" + sample.getStatus());
        report.put("sampleRows", rows);
        System.out.println("[fixture-prep] upserted=" + upserted + " sampleRows=" + rows);
    }

    @Test
    @Order(3)
    @DisplayName("3b) 143 条全量质量断言（主键唯一/向量 1024 非零/元数据合法/部门语义一致）")
    void fullQualityAssertions() throws Exception {
        var client = nativeService.client();
        String expr = "id >= 0";
        var result = client.query(QueryParam.newBuilder().withCollectionName(FIXTURE_COLLECTION)
                .withExpr(expr)
                .withOutFields(List.of("id", "vector", "tenant_id", "knowledge_id", "dept_all", "dept_ids",
                        "perm_version", "status"))
                .withLimit(200L).build());
        assertEquals(0, result.getStatus(), "全量查询失败：" + result.getStatus());
        var wrapper = new QueryResultsWrapper(result.getData());
        long rows = wrapper.getRowCount();
        assertEquals(143, rows, "fixture 必须恰好 143 条");

        var idField = wrapper.getFieldWrapper("id");
        Set<Long> ids = new LinkedHashSet<>();
        int blankVector = 0;
        int badTenant = 0;
        int badKnowledge = 0;
        int badPerm = 0;
        int badStatus = 0;
        int deptAllRows = 0;
        int customRows = 0;
        int deptSemanticViolation = 0;
        var vectorField = wrapper.getFieldWrapper("vector");
        assertEquals(1024, vectorField.getDim(), "向量维度必须 1024");

        for (int i = 0; i < rows; i++) {
            ids.add(((Number) idField.valueByIdx(i)).longValue());
            Object vec = vectorField.valueByIdx(i);
            boolean nonZero = false;
            if (vec instanceof List<?> list) {
                for (Object v : list) {
                    if (v instanceof Number n && Math.abs(n.doubleValue()) > 1e-9) {
                        nonZero = true;
                        break;
                    }
                }
            }
            if (!nonZero) {
                blankVector++;
            }
            long tenant = ((Number) wrapper.getFieldWrapper("tenant_id").valueByIdx(i)).longValue();
            long knowledge = ((Number) wrapper.getFieldWrapper("knowledge_id").valueByIdx(i)).longValue();
            long perm = ((Number) wrapper.getFieldWrapper("perm_version").valueByIdx(i)).longValue();
            long status = ((Number) wrapper.getFieldWrapper("status").valueByIdx(i)).longValue();
            boolean deptAll = Boolean.TRUE.equals(wrapper.getFieldWrapper("dept_all").valueByIdx(i));
            Object deptIds = wrapper.getFieldWrapper("dept_ids").valueByIdx(i);
            if (tenant != 1L) {
                badTenant++;
            }
            if (knowledge < 3L || knowledge > 6L) {
                badKnowledge++;
            }
            if (perm < 1L) {
                badPerm++;
            }
            if (status != 0L) {
                badStatus++;
            }
            boolean isList = deptIds instanceof List<?>;
            int deptSize = isList ? ((List<?>) deptIds).size() : -1;
            if (deptAll) {
                deptAllRows++;
                if (deptSize != 0) {
                    deptSemanticViolation++;
                }
            } else {
                customRows++;
                if (!isList || deptSize <= 0) {
                    deptSemanticViolation++;
                }
            }
        }
        ObjectNode quality = mapper.createObjectNode();
        quality.put("rows", rows);
        quality.put("uniqueIds", ids.size());
        quality.put("blankVector", blankVector);
        quality.put("badTenant", badTenant);
        quality.put("badKnowledge", badKnowledge);
        quality.put("badPerm", badPerm);
        quality.put("badStatus", badStatus);
        quality.put("deptAllRows", deptAllRows);
        quality.put("customRows", customRows);
        quality.put("deptSemanticViolation", deptSemanticViolation);
        report.set("qualityAssertions", quality);
        System.out.println("[fixture-prep][quality] " + quality);

        assertEquals(143, ids.size(), "主键必须唯一（143 个不同 id）");
        assertEquals(0, blankVector, "向量必须非零");
        assertEquals(0, badTenant, "tenant_id 必须为 1");
        assertEquals(0, badKnowledge, "knowledge_id 必须在 3..6");
        assertEquals(0, badPerm, "perm_version 必须 >=1");
        assertEquals(0, badStatus, "status 必须为 0");
        assertEquals(0, deptSemanticViolation, "dept_all 与 dept_ids 语义必须一致（ALL→空数组；CUSTOM→非空）");
    }

    @Test
    @Order(4)
    @DisplayName("4) 建 fixture 别名 + load 至 Loaded + STRONG 已知 query 抽查命中 gold")
    void aliasLoadAndStrongProbe() throws Exception {
        MilvusServiceClient client = nativeService.client();
        var created = client.createAlias(CreateAliasParam.newBuilder()
                .withCollectionName(FIXTURE_COLLECTION).withAlias(FIXTURE_ALIAS).build());
        if (created.getStatus() != 0) {
            client.alterAlias(io.milvus.param.alias.AlterAliasParam.newBuilder()
                    .withCollectionName(FIXTURE_COLLECTION).withAlias(FIXTURE_ALIAS).build());
        }
        nativeService.load(FIXTURE_COLLECTION);

        // 已知 query：取 gold 题首条问题的前 12 字，用真实 embedding 检索 fixture 集合
        Map<String, Object> gold = jdbc.queryForMap(
                "SELECT id, knowledge_id, LEFT(content, 12) AS q FROM ai_knowledge_segment "
                        + "WHERE tenant_id = 1 AND knowledge_id = 3 AND deleted = 0 AND status = 0 ORDER BY id LIMIT 1");
        long goldId = ((Number) gold.get("id")).longValue();
        String q = String.valueOf(gold.get("q")).trim();
        var embedding = modelService.getEmbeddingModel(3L);
        List<Float> vector = toList(embedding.embed(q));
        long perm = jdbc.queryForObject("SELECT perm_version FROM ai_knowledge WHERE id = 3", Long.class);
        var search = client.search(io.milvus.param.dml.SearchParam.newBuilder()
                .withCollectionName(FIXTURE_ALIAS).withVectorFieldName("vector")
                .withVectors(List.of(vector)).withTopK(5)
                .withMetricType(io.milvus.param.MetricType.COSINE)
                .withExpr("tenant_id == 1 and knowledge_id == 3 and perm_version == " + perm
                        + " and dept_all == true and status == 0")
                .withConsistencyLevel(io.milvus.common.clientenum.ConsistencyLevelEnum.STRONG)
                .build());
        var wrapper = new io.milvus.response.SearchResultsWrapper(search.getData().getResults());
        List<Long> ids = new ArrayList<>();
        for (var s : wrapper.getIDScore(0)) {
            ids.add(s.getLongID());
        }
        report.put("probeQuery", q);
        report.put("probeGold", goldId);
        report.put("probeHits", ids.toString());
        report.put("probeGoldHit", ids.contains(goldId));
        System.out.println("[fixture-prep] STRONG probe q=" + q + " gold=" + goldId + " hits=" + ids);
        assertTrue(ids.contains(goldId), "STRONG 抽查必须命中 gold：" + ids);
    }

    @Test
    @Order(5)
    @DisplayName("5) 效度与零写入：fixture 计数=143、生产计数未变、实际 alias 为 fixture")
    void validityAndZeroProductionWrite() throws Exception {
        long fixtureRows = rowCount(FIXTURE_COLLECTION);
        long prodRowsAfter = rowCount(PROD_COLLECTION);
        report.put("fixtureRows", fixtureRows);
        report.put("prodRowsAfter", prodRowsAfter);
        report.put("prodWriteZero", prodRowsBefore == prodRowsAfter);
        assertEquals(143, fixtureRows, "fixture 集合应为 143 条");
        assertEquals(prodRowsBefore, prodRowsAfter, "生产集合必须零写入（计数不变）");
        assertNotEquals(properties.getAlias(), FIXTURE_ALIAS);

        // 资源登记
        ObjectNode registry = mapper.createObjectNode();
        registry.put("batch", "续批十三 第3/4部分");
        registry.put("purpose", "88 题四路终验 + 双引擎探针矩阵 + 延迟补测（fixture 数据）");
        registry.put("collection", FIXTURE_COLLECTION);
        registry.put("alias", FIXTURE_ALIAS);
        registry.put("rows", fixtureRows);
        registry.put("embedding", "text-embedding-v3 dim=1024");
        registry.put("index", "FLAT/COSINE");
        registry.put("createdAt", java.time.LocalDateTime.now().toString());
        registry.put("cleanup", "dropAlias(" + FIXTURE_ALIAS + ") → dropCollection(" + FIXTURE_COLLECTION
                + ")；仅限本 fixture，生产集合不动");
        ArrayNode fields = registry.putArray("scalarFields");
        for (String f : List.of("tenant_id", "knowledge_id", "dept_all", "dept_ids", "perm_version", "status")) {
            fields.add(f);
        }
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve("milvus-fixture-registry.json"),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(registry));
        Files.writeString(OUT.resolve("milvus-fixture-prep-report.json"),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(report));
    }

    /** DashScope 偶发返回 application/octet-stream（网关抖动）：小批量 + 有限重试 */
    private List<float[]> embedWithRetry(org.springframework.ai.embedding.EmbeddingModel embedding,
                                         List<String> texts) throws InterruptedException {
        RuntimeException last = null;
        for (int attempt = 1; attempt <= 4; attempt++) {
            try {
                return embedding.embed(texts);
            } catch (RuntimeException ex) {
                last = ex;
                System.out.println("[fixture-prep][embedding retry] attempt=" + attempt + " err=" + ex.getMessage());
                Thread.sleep(300L * attempt);
            }
        }
        throw last;
    }

    // ========== helpers ==========

    private ObjectNode describe(String collection) throws Exception {
        MilvusServiceClient client = nativeService.client();
        var desc = client.describeCollection(DescribeCollectionParam.newBuilder()
                .withCollectionName(collection).build());
        assertEquals(0, desc.getStatus(), "describe 失败：" + collection);
        ObjectNode node = mapper.createObjectNode();
        ArrayNode fields = node.putArray("fields");
        desc.getData().getSchema().getFieldsList().forEach(f -> {
            ObjectNode field = mapper.createObjectNode();
            field.put("name", f.getName());
            field.put("type", f.getDataType().name());
            field.put("isPrimaryKey", f.getIsPrimaryKey());
            if (f.getDataType() == io.milvus.grpc.DataType.FloatVector) {
                field.put("dim", f.getTypeParamsList().stream()
                        .filter(kv -> "dim".equals(kv.getKey())).map(kv -> kv.getValue()).findFirst().orElse("?"));
            }
            if (f.getDataType() == io.milvus.grpc.DataType.Array) {
                field.put("elementType", f.getElementType().name());
            }
            fields.add(field);
        });
        var index = client.describeIndex(DescribeIndexParam.newBuilder().withCollectionName(collection).build());
        String indexDesc = index.getStatus() == 0 && index.getData() != null
                ? index.getData().getIndexDescriptionsList().stream()
                .map(d -> d.getIndexName() + "/" + d.getParamsList().stream()
                        .map(kv -> kv.getKey() + "=" + kv.getValue())
                        .collect(java.util.stream.Collectors.joining("&")))
                .collect(java.util.stream.Collectors.joining(","))
                : "describe-index-status=" + index.getStatus();
        node.put("index", indexDesc);
        return node;
    }

    private long rowCount(String collection) throws Exception {
        var r = nativeService.client().query(QueryParam.newBuilder()
                .withCollectionName(collection).withExpr("id >= 0")
                .withOutFields(List.of("id")).withLimit(16384L).build());
        return r.getStatus() == 0 && r.getData() != null
                ? new QueryResultsWrapper(r.getData()).getRowCount() : -1;
    }

    private static List<Float> toList(float[] values) {
        List<Float> list = new ArrayList<>(values.length);
        for (float v : values) {
            list.add(v);
        }
        return list;
    }
}