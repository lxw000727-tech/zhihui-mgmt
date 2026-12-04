package cn.iocoder.yudao;

import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalBudgetProperties;
import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalEngineProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.ElasticsearchIndexService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 任务 3 验收：ES v2 真实元数据 + 读别名 + 与 MySQL 路语义一致（gold 命中）。
 * 默认不跑（*IT）；显式：mvn -pl yudao-server -Dtest=ElasticsearchMetadataIT test
 */
@Tag("integration")
@SpringBootTest(classes = cn.iocoder.yudao.server.YudaoServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"local", "integration"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ElasticsearchMetadataIT {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private RetrievalEngineProperties engineProperties;
    @Autowired
    private RetrievalBudgetProperties budgetProperties;

    private ElasticsearchIndexService service;

    @BeforeAll
    void setUp() {
        service = new ElasticsearchIndexService();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "properties", engineProperties);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "budgetProperties", budgetProperties);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "jdbcTemplate", jdbc);
        service.init();
        assertTrue(service.isAvailable(), "ES 客户端应就绪");
    }

    @Test
    void readsThroughAliasWithRealMetadata() throws Exception {
        assertEquals(engineProperties.getEsReadAlias(), service.readTarget(), "必须经读别名读取");

        // 库 3 为 ALL：过滤 dept_all=true，且文档数应与源库一致
        Long permVersion = jdbc.queryForObject(
                "SELECT perm_version FROM ai_knowledge WHERE id = 3 AND tenant_id = 1", Long.class);
        long indexCount = service.count(engineProperties.getEsReadAlias());
        long sourceCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_knowledge_segment WHERE tenant_id = 1 AND deleted = 0 AND status = 0",
                Long.class);
        assertEquals(sourceCount, indexCount, "索引文档数应与源库一致");

        KnowledgeFilter filter = new KnowledgeFilter(1L, 3L, java.util.Collections.emptySet(), true, permVersion);
        List<Long> hits = service.search("销售退货流程", filter, 5);
        assertFalse(hits.isEmpty(), "别名读应有命中");
        // 命中必须属于库 3 且当前租户（元数据过滤生效）
        for (Long id : hits) {
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT knowledge_id, tenant_id FROM ai_knowledge_segment WHERE id = ?", id);
            assertEquals(3L, ((Number) row.get("knowledge_id")).longValue());
            assertEquals(1L, ((Number) row.get("tenant_id")).longValue());
        }
    }

    @Test
    void placeholderDeptScopeIsGone() throws Exception {
        // 抽样 10 条：v2 文档不得再有 dept_scope 占位字段，必须有 dept_all/dept_ids/permission_version
        List<Long> ids = service.search("制度", new KnowledgeFilter(1L, 4L, java.util.Collections.emptySet(), true,
                jdbc.queryForObject("SELECT perm_version FROM ai_knowledge WHERE id = 4", Long.class)), 10);
        for (Long id : ids) {
            String doc = org.apache.http.util.EntityUtils.toString(
                    ((org.elasticsearch.client.RestClient) org.springframework.test.util.ReflectionTestUtils
                            .getField(service, "restClient"))
                            .performRequest(new org.elasticsearch.client.Request("GET",
                                    "/" + engineProperties.getEsReadAlias() + "/_doc/" + id)).getEntity());
            assertFalse(doc.contains("\"dept_scope\""), "v2 不得写入 dept_scope 占位常量");
            assertTrue(doc.contains("\"dept_all\""));
            assertTrue(doc.contains("\"permission_version\""));
        }
    }

    @Test
    void semanticConsistencyOnGold() throws Exception {
        // 8 条抽样：MySQL 路与 ES 路（同过滤）都必须命中该分段（gold containment）
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, knowledge_id, LEFT(content, 12) AS q FROM ai_knowledge_segment "
                        + "WHERE tenant_id = 1 AND deleted = 0 AND status = 0 ORDER BY id LIMIT 8");
        int both = 0;
        for (Map<String, Object> row : rows) {
            long segmentId = ((Number) row.get("id")).longValue();
            long knowledgeId = ((Number) row.get("knowledge_id")).longValue();
            String q = String.valueOf(row.get("q")).trim();
            if (q.isEmpty()) {
                continue;
            }
            List<Long> mysqlIds = jdbc.queryForList(
                    "SELECT id FROM ai_knowledge_segment WHERE tenant_id = 1 AND knowledge_id = ? AND deleted = 0 "
                            + "AND status = 0 AND MATCH(content) AGAINST (? IN NATURAL LANGUAGE MODE) "
                            + "ORDER BY MATCH(content) AGAINST (? IN NATURAL LANGUAGE MODE) DESC, id ASC LIMIT 5",
                    Long.class, knowledgeId, q, q);
            Long perm = jdbc.queryForObject("SELECT perm_version FROM ai_knowledge WHERE id = ?", Long.class,
                    knowledgeId);
            String mode = jdbc.queryForObject("SELECT dept_scope_mode FROM ai_knowledge WHERE id = ?",
                    String.class, knowledgeId);
            Set<Long> depts = "ALL".equalsIgnoreCase(mode) ? Set.of() : new java.util.LinkedHashSet<>(
                    jdbc.queryForList("SELECT dept_id FROM ai_knowledge_dept WHERE knowledge_id = ? AND deleted = 0",
                            Long.class, knowledgeId));
            List<Long> esIds = service.search(q, new KnowledgeFilter(1L, knowledgeId, depts,
                    "ALL".equalsIgnoreCase(mode), perm), 5);
            assertTrue(mysqlIds.contains(segmentId), "MySQL 路应命中 gold：" + q);
            assertTrue(esIds.contains(segmentId), "ES 路应命中 gold：" + q);
            both++;
        }
        assertEquals(8, both, "8 条抽样两路都应命中 gold");
    }
}