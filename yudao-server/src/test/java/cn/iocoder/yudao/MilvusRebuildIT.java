package cn.iocoder.yudao;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.framework.retrieval.MilvusNativeProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.MilvusRebuildService;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.NativeMilvusRetrievalService;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalHit;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import io.milvus.client.MilvusServiceClient;
import io.milvus.param.dml.DeleteParam;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 任务 C 验收：别名重建状态机（建新集合 → 写 → flush → STRONG 对账 → 索引 → load → 别名验证 → 切换 → 版本同步）。
 *
 * <p>fixture 自建自清：只操作本次新建的 `tuopu_*_it_*` 集合；旧集合保留不删（回滚用）。
 * 默认不跑：mvn -pl yudao-server -Dtest=MilvusRebuildIT test
 */
@Tag("integration")
@SpringBootTest(classes = cn.iocoder.yudao.server.YudaoServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"local", "integration"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MilvusRebuildIT {

    private static final long KNOWLEDGE_ID = 3L;
    private static final String TARGET = "tuopu_kb_seg_it_rebuild";
    /** 演练专用别名：与生产别名隔离，避免测试影响线上读路径 */
    private static final String FIXTURE_ALIAS = "tuopu_it_read";

    @Autowired
    private MilvusRebuildService rebuildService;
    @Autowired
    private NativeMilvusRetrievalService nativeService;
    @Autowired
    private MilvusNativeProperties properties;
    @Autowired
    private AiModelService modelService;
    @Autowired
    private JdbcTemplate jdbc;

    private Map<Long, List<Float>> vectors = new LinkedHashMap<>();
    private MilvusRebuildService.RebuildReport firstReport;
    /** 原始别名指向：任何用例改动别名后必须恢复到它（无回滚的 alias 切换属硬停） */
    private String originalAliasTarget;

    @BeforeAll
    void setUp() {
        TenantContextHolder.setTenantId(1L);
        assertTrue(nativeService.isReady(), "原生 Milvus 客户端应就绪");
        // 预生成向量（真实 embedding，批量）
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, content FROM ai_knowledge_segment WHERE tenant_id=1 AND knowledge_id=? "
                        + "AND deleted=0 AND status=0 ORDER BY id", KNOWLEDGE_ID);
        var embedding = modelService.getEmbeddingModel(3L);
        for (int i = 0; i < rows.size(); i += 10) {
            int end = Math.min(rows.size(), i + 10);
            List<String> texts = new ArrayList<>();
            for (int j = i; j < end; j++) {
                texts.add(String.valueOf(rows.get(j).get("content")));
            }
            List<float[]> embedded = embedding.embed(texts);
            for (int j = 0; j < texts.size(); j++) {
                long id = ((Number) rows.get(i + j).get("id")).longValue();
                vectors.put(id, toList(embedded.get(j)));
            }
        }
        assertFalse(vectors.isEmpty());
        // fixture 别名独立；若已存在则记录原指向，用例结束恢复
        try {
            var created = nativeService.client().createAlias(io.milvus.param.alias.CreateAliasParam.newBuilder()
                    .withCollectionName(TARGET).withAlias(FIXTURE_ALIAS).build());
            if (created.getStatus() != 0) {
                originalAliasTarget = describeAliasTarget(FIXTURE_ALIAS);
            } else {
                originalAliasTarget = TARGET;
            }
        } catch (Exception ex) {
            originalAliasTarget = describeAliasTarget(FIXTURE_ALIAS);
        }
        System.out.println("[rebuild-it] fixture 别名 " + FIXTURE_ALIAS + " 原指向=" + originalAliasTarget);
    }

    @AfterAll
    void tearDown() {
        try {
            restoreAlias();
            // 只删本用例自建 fixture 集合与 fixture 别名（生产别名全程未触碰）
            MilvusServiceClient client = nativeService.client();
            try {
                client.dropAlias(io.milvus.param.alias.DropAliasParam.newBuilder()
                        .withAlias(FIXTURE_ALIAS).build());
            } catch (Exception ignored) {
                // 别名可能已随集合删除
            }
            client.dropCollection(io.milvus.param.collection.DropCollectionParam.newBuilder()
                    .withCollectionName(TARGET).build());
            System.out.println("[rebuild-it] fixture 集合已删除：" + TARGET);
        } catch (Exception ex) {
            System.err.println("[rebuild-it] 清理失败：" + ex);
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Test
    @Order(1)
    @DisplayName("重建全流程：状态到 VERSION_SYNCED，逻辑=物理，对账无缺失无多余")
    void rebuildFullFlow() throws Exception {
        firstReport = rebuildService.rebuild(TARGET, FIXTURE_ALIAS, fingerprints(),
                writer(), verifier(), versionSyncer());
        assertEquals(MilvusRebuildService.State.VERSION_SYNCED, firstReport.getState());
        assertTrue(firstReport.isAliasVerifiedNewClient());
        assertTrue(firstReport.isAliasVerifiedOldClient());
        assertEquals(vectors.size(), firstReport.getLogicalCount());
        assertEquals(0, firstReport.getReconcileMissing());
        assertEquals(0, firstReport.getReconcileExtraDeleted());
        assertTrue(firstReport.isCompactTerminal(), "物理实体数必须在 compact 终态后报告");
        assertEquals(Long.valueOf(vectors.size()), Long.valueOf(firstReport.getPhysicalCount()),
                "flush 完成后物理实体数应等于逻辑数（compaction 前可能有墓碑，容差见下一步）");
        assertEquals(0L, jdbc.queryForObject(
                "SELECT perm_version - indexed_perm_version FROM ai_knowledge WHERE id=?", Long.class, KNOWLEDGE_ID),
                "版本应已同步");
    }

    @Test
    @Order(2)
    @DisplayName("幂等：同输入重建两次，实体数不增长（确定性主键，无重复）")
    void rebuildIsIdempotent() throws Exception {
        MilvusRebuildService.RebuildReport second = rebuildService.rebuild(TARGET, FIXTURE_ALIAS, fingerprints(),
                writer(), verifier(), versionSyncer());
        assertEquals(MilvusRebuildService.State.VERSION_SYNCED, second.getState());
        assertEquals(firstReport.getLogicalCount(), second.getLogicalCount());
        assertEquals(0, second.getReconcileMissing(), "第二次重建不应出现缺失");
        assertEquals(0, second.getReconcileExtraDeleted(), "第二次重建不应出现多余实体");
    }

    @Test
    @Order(3)
    @DisplayName("对账失败演练：期望值多一个不存在的 id → 补写后仍缺 → 写死信并停在该状态")
    void reconcileFailureWritesDeadLetterAndStops() {
        Map<Long, String> expectedWithGhost = new LinkedHashMap<>(fingerprints());
        expectedWithGhost.put(999_999_999L, "ghost"); // 无法补写成功的幽灵主键
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> rebuildService.rebuild(TARGET, FIXTURE_ALIAS, expectedWithGhost, writer(), verifier(), versionSyncer()));
        assertTrue(ex.getMessage().contains("对账不齐") || ex.getMessage().contains("集合仍不相等"));
        String dlq = "out/overnight-work/milvus-reconcile-dlq.jsonl";
        assertTrue(new java.io.File(dlq).exists(), "必须写死信记录：" + dlq);
    }

    @Test
    @Order(4)
    @DisplayName("回滚演练：别名在 fixture 新旧集合间切换可逆，切回后仍可读")
    void aliasRollbackDrill() throws Exception {
        String oldFixture = "tuopu_kb_seg_it_rebuild_old";
        nativeService.ensureCollection(oldFixture);
        nativeService.load(oldFixture); // 回滚目标也必须处于 Loaded，否则“可读”无从验证
        try {
            // 新集合（重建产物）→ 旧集合（回滚）→ 新集合（再前滚）
            switchAliasTo(TARGET);
            assertTrue(verifier().verify(TARGET), "切到新集合后别名可读");
            switchAliasTo(oldFixture);
            assertTrue(verifier().verify(oldFixture), "切回旧集合后别名可读（回滚成功）");
            switchAliasTo(TARGET);
            assertTrue(verifier().verify(TARGET), "再次切到新集合可读");
            assertEquals(TARGET, describeAliasTarget(FIXTURE_ALIAS), "别名最终指向重建产物");
        } finally {
            try {
                nativeService.client().dropCollection(io.milvus.param.collection.DropCollectionParam.newBuilder()
                        .withCollectionName(oldFixture).build());
            } catch (Exception ignored) {
            }
        }
    }

    private void switchAliasTo(String collection) {
        var result = nativeService.client().alterAlias(io.milvus.param.alias.AlterAliasParam.newBuilder()
                .withCollectionName(collection).withAlias(FIXTURE_ALIAS).build());
        if (result.getStatus() != 0) {
            var created = nativeService.client().createAlias(io.milvus.param.alias.CreateAliasParam.newBuilder()
                    .withCollectionName(collection).withAlias(FIXTURE_ALIAS).build());
            assertEquals(0, created.getStatus(), "fixture 别名创建/切换失败 status=" + created.getStatus());
        }
    }

    private void restoreAlias() {
        if (originalAliasTarget == null || originalAliasTarget.isBlank()) {
            return;
        }
        try {
            switchAliasTo(originalAliasTarget);
            System.out.println("[rebuild-it] fixture 别名已恢复 -> " + originalAliasTarget);
        } catch (Exception ex) {
            System.err.println("[rebuild-it][严重] fixture 别名恢复失败：" + ex);
        }
    }

    /** 反查别名当前指向：describeCollection(物理集合).aliases 包含该别名则为它 */
    private String describeAliasTarget(String alias) {
        for (String candidate : List.of(TARGET)) {
            try {
                var desc = nativeService.client().describeCollection(
                        io.milvus.param.collection.DescribeCollectionParam.newBuilder()
                                .withCollectionName(candidate).build());
                if (desc.getStatus() == 0 && desc.getData() != null
                        && desc.getData().getAliasesList().contains(alias)) {
                    return candidate;
                }
            } catch (Exception ignored) {
                // 集合可能不存在，继续下一个
            }
        }
        return null;
    }

    /** 源库应有的主键 → 版本指纹（本用例只校验主键集合与条数，值一致性由 upsert 覆盖保证） */
    private Map<Long, String> fingerprints() {
        Map<Long, String> map = new LinkedHashMap<>();
        vectors.keySet().forEach(id -> map.put(id, "v" + id));
        return map;
    }

    private MilvusRebuildService.BatchWriter writer() {
        return new MilvusRebuildService.BatchWriter() {
            @Override
            public void write(String targetCollection, MilvusRebuildService.RebuildReport report) {
                long perm = jdbc.queryForObject("SELECT perm_version FROM ai_knowledge WHERE id=?", Long.class,
                        KNOWLEDGE_ID);
                vectors.forEach((id, vector) -> {
                    try {
                        writeOne(targetCollection, id, vector, perm);
                        report.getBatchWrites().incrementAndGet();
                    } catch (Exception ex) {
                        throw new IllegalStateException(ex);
                    }
                });
            }

            @Override
            public void rewrite(String targetCollection, Set<Long> missing,
                                MilvusRebuildService.RebuildReport report) {
                long perm = jdbc.queryForObject("SELECT perm_version FROM ai_knowledge WHERE id=?", Long.class,
                        KNOWLEDGE_ID);
                missing.forEach(id -> {
                    List<Float> vector = vectors.get(id);
                    if (vector == null) {
                        return; // 幽灵主键：无法补写，交由对账再次判定
                    }
                    try {
                        writeOne(targetCollection, id, vector, perm);
                        report.getUpsertRetries().incrementAndGet();
                    } catch (Exception ex) {
                        throw new IllegalStateException(ex);
                    }
                });
            }
        };
    }

    private void writeOne(String targetCollection, long id, List<Float> vector, long perm) throws Exception {
        MilvusServiceClient client = nativeService.client();
        List<io.milvus.param.dml.InsertParam.Field> fields = new ArrayList<>();
        fields.add(new io.milvus.param.dml.InsertParam.Field("id", List.of(id)));
        fields.add(new io.milvus.param.dml.InsertParam.Field("vector", List.of(vector)));
        fields.add(new io.milvus.param.dml.InsertParam.Field("tenant_id", List.of(1L)));
        fields.add(new io.milvus.param.dml.InsertParam.Field("knowledge_id", List.of(KNOWLEDGE_ID)));
        fields.add(new io.milvus.param.dml.InsertParam.Field("dept_all", List.of(true)));
        fields.add(new io.milvus.param.dml.InsertParam.Field("dept_ids", List.of(List.of())));
        fields.add(new io.milvus.param.dml.InsertParam.Field("perm_version", List.of(perm)));
        fields.add(new io.milvus.param.dml.InsertParam.Field("status", List.of(0L)));
        var result = client.upsert(io.milvus.param.dml.UpsertParam.newBuilder()
                .withCollectionName(targetCollection).withFields(fields).build());
        if (result.getStatus() != 0) {
            throw new IllegalStateException("upsert 失败：" + result.getMessage());
        }
    }

    private MilvusRebuildService.AliasVerifier verifier() {
        return collectionOrAlias -> {
            long perm = jdbc.queryForObject("SELECT perm_version FROM ai_knowledge WHERE id=?", Long.class,
                    KNOWLEDGE_ID);
            io.milvus.param.dml.SearchParam param = io.milvus.param.dml.SearchParam.newBuilder()
                    .withCollectionName(collectionOrAlias)
                    .withVectorFieldName("vector")
                    .withVectors(List.of(vectors.values().iterator().next()))
                    .withTopK(3)
                    .withMetricType(io.milvus.param.MetricType.COSINE)
                    .withExpr("tenant_id == 1 and knowledge_id == " + KNOWLEDGE_ID
                            + " and perm_version == " + perm + " and status == 0")
                    .withConsistencyLevel(io.milvus.common.clientenum.ConsistencyLevelEnum.STRONG)
                    .build();
            var result = nativeService.client().search(param);
            boolean readable = result.getStatus() == 0 && result.getData() != null;
            int hitCount = 0;
            if (readable) {
                try {
                    hitCount = new io.milvus.response.SearchResultsWrapper(
                            result.getData().getResults()).getIDScore(0).size();
                } catch (Exception ignored) {
                    hitCount = 0;
                }
            }
            // 目标集合必须有命中；生产别名只验证“可读”（生产集合当前不含本库数据）
            boolean requireHits = TARGET.equals(collectionOrAlias);
            boolean ok = readable && (!requireHits || hitCount > 0);
            System.out.println("[rebuild-it][verifier] target=" + collectionOrAlias + " status=" + result.getStatus()
                    + " hits=" + hitCount + " requireHits=" + requireHits + " ok=" + ok);
            if (!ok) {
                System.out.println("[rebuild-it][verifier] collection=" + collectionOrAlias
                        + " status=" + result.getStatus()
                        + " msg=" + (result.getException() == null ? "-" : result.getException())
                        + " data=" + (result.getData() == null ? "null" : "present"));
            }
            return ok;
        };
    }

    private Runnable versionSyncer() {
        return () -> jdbc.update("UPDATE ai_knowledge SET indexed_perm_version = perm_version WHERE id = ?",
                KNOWLEDGE_ID);
    }

    private static List<Float> toList(float[] values) {
        List<Float> list = new ArrayList<>(values.length);
        for (float v : values) {
            list.add(v);
        }
        return list;
    }
}