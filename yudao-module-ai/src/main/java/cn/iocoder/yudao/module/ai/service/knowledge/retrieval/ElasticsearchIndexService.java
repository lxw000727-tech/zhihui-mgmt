package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeSegmentDO;
import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalBudgetProperties;
import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalEngineProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.EsFilterTranslator;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.HttpHost;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.util.EntityUtils;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.RestClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * ES 关键词索引同步与查询（v2：真实元数据 + 读别名）。
 *
 * <p>元数据（v2）：tenant_id、knowledge_id、doc_id、chunk_id、dept_all（布尔）、dept_ids（long 数组，ALL 时为空）、
 * permission_version（库当前 perm_version）。**不再写入 `dept_scope="ALL"` 这类占位常量**。
 *
 * <p>读路径：存在读别名（esReadAlias）时经别名查询，便于零停机切换与回滚；否则回退旧索引（保留不删）。
 *
 * <p>故障语义：查询失败原样上抛（分类器落 infra）；缺 hits.hits 节点抛 ENGINE_EMPTY_RESPONSE，
 * 不静默返回空列表。
 */
@Slf4j
@Service
public class ElasticsearchIndexService {

    @Resource
    private RetrievalEngineProperties properties;
    @Resource
    private RetrievalBudgetProperties budgetProperties;
    @Resource
    private JdbcTemplate jdbcTemplate;

    private RestClient restClient;
    private volatile boolean indexReady = false;
    /** 实际读取目标：别名优先，否则旧索引 */
    private volatile String readTarget;
    private final ConcurrentLinkedQueue<AiKnowledgeSegmentDO> retryQueue = new ConcurrentLinkedQueue<>();

    @PostConstruct
    public void init() {
        try {
            int connectMs = (int) Math.min(budgetProperties.getInnerConnectTimeoutMs(), Integer.MAX_VALUE);
            int socketMs = (int) Math.min(budgetProperties.getInnerReadTimeoutMs(), Integer.MAX_VALUE);
            restClient = RestClient.builder(HttpHost.create(properties.getEsUrl()))
                    .setRequestConfigCallback(config -> config
                            .setConnectTimeout(connectMs)
                            .setSocketTimeout(socketMs))
                    .build();
            log.info("[ElasticsearchIndexService] ES 内层超时 connect={}ms socket={}ms", connectMs, socketMs);
            ensureIndex();
        } catch (Exception ex) {
            log.error("[ElasticsearchIndexService][ES 初始化失败，关键词路将保持 MySQL] url={} err={}",
                    properties.getEsUrl(), ex.toString());
        }
    }

    @PreDestroy
    public void close() {
        try {
            if (restClient != null) {
                restClient.close();
            }
        } catch (Exception ignored) {
        }
    }

    public boolean isAvailable() {
        return restClient != null && indexReady;
    }

    /** 当前读目标（测试/报告用） */
    public String readTarget() {
        return readTarget;
    }

    private void ensureIndex() throws Exception {
        if (aliasExists(properties.getEsReadAlias())) {
            readTarget = properties.getEsReadAlias();
            indexReady = true;
            log.info("[ensureIndex][经读别名查询] alias={} -> {}", readTarget, resolveAliasIndices(readTarget));
            return;
        }
        if (!indexExists(properties.getEsIndex())) {
            createIndex(properties.getEsIndex(), false);
        }
        readTarget = properties.getEsIndex();
        indexReady = true;
        log.info("[ensureIndex][v2 别名不存在，回退旧索引] index={}", readTarget);
    }

    private boolean indexExists(String index) throws Exception {
        Request exists = new Request("HEAD", "/" + index);
        return restClient.performRequest(exists).getStatusLine().getStatusCode() == 200;
    }

    private boolean aliasExists(String alias) throws Exception {
        Request request = new Request("HEAD", "/_alias/" + alias);
        return restClient.performRequest(request).getStatusLine().getStatusCode() == 200;
    }

    private List<String> resolveAliasIndices(String alias) {
        try {
            Request request = new Request("GET", "/_alias/" + alias);
            String body = EntityUtils.toString(restClient.performRequest(request).getEntity());
            List<String> indices = new ArrayList<>();
            com.fasterxml.jackson.databind.JsonNode root =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
            root.fieldNames().forEachRemaining(indices::add);
            return indices;
        } catch (Exception ex) {
            return List.of();
        }
    }

    /** 建索引：v2 带 dept_all/dept_ids；v1 兼容旧映射（保留回滚用） */
    public void createIndex(String index, boolean v2) throws Exception {
        String common = "{\"settings\":{\"analysis\":{\"analyzer\":{\"ngram_analyzer\":{\"type\":\"custom\","
                + "\"tokenizer\":\"ngram_tokenizer\",\"filter\":[\"lowercase\"]}},"
                + "\"tokenizer\":{\"ngram_tokenizer\":{\"type\":\"ngram\",\"min_gram\":2,\"max_gram\":3,"
                + "\"token_chars\":[\"letter\",\"digit\"]}}}},"
                + "\"mappings\":{\"properties\":{"
                + "\"content\":{\"type\":\"text\",\"analyzer\":\"ngram_analyzer\",\"search_analyzer\":\"ngram_analyzer\"},"
                + "\"tenant_id\":{\"type\":\"long\"},\"knowledge_id\":{\"type\":\"long\"},"
                + "\"doc_id\":{\"type\":\"long\"},\"chunk_id\":{\"type\":\"long\"},";
        String v2Tail = "\"dept_all\":{\"type\":\"boolean\"},\"dept_ids\":{\"type\":\"long\"},"
                + "\"permission_version\":{\"type\":\"long\"},\"status\":{\"type\":\"integer\"}}}}";
        String v1Tail = "\"dept_scope\":{\"type\":\"keyword\"},\"permission_version\":{\"type\":\"long\"},"
                + "\"status\":{\"type\":\"integer\"}}}}";
        Request create = new Request("PUT", "/" + index);
        create.setEntity(new StringEntity(common + (v2 ? v2Tail : v1Tail), ContentType.APPLICATION_JSON));
        restClient.performRequest(create);
        log.info("[createIndex] index={} v2={}", index, v2);
    }

    /** 写入一条分段（含真实元数据） */
    public void syncSegment(Long tenantId, AiKnowledgeSegmentDO segment) {
        if (!isAvailable() || segment == null || segment.getId() == null) {
            return;
        }
        try {
            doIndex(readTarget, tenantId, segment);
        } catch (Exception ex) {
            log.error("[syncSegment][ES 写入失败，进入重试队列] segmentId={} err={}", segment.getId(), ex.toString());
            retryQueue.offer(segment);
        }
    }

    /** 写入到指定索引（迁移/重建用） */
    public void indexInto(String indexName, Long tenantId, AiKnowledgeSegmentDO segment) throws Exception {
        doIndex(indexName, tenantId, segment);
    }

    public void deleteSegment(Long segmentId) {
        if (!isAvailable() || segmentId == null) {
            return;
        }
        try {
            Request delete = new Request("DELETE", "/" + readTarget + "/_doc/" + segmentId);
            restClient.performRequest(delete);
        } catch (Exception ex) {
            log.warn("[deleteSegment][ES 删除失败] segmentId={} err={}", segmentId, ex.toString());
        }
    }

    /**
     * 元数据取自库中现值；库中不存在该知识库时不写占位常量，直接跳过并告警
     * （宁可不索引，也不写错权限）。
     */
    private void doIndex(String indexName, Long tenantId, AiKnowledgeSegmentDO segment) throws Exception {
        Map<String, Object> knowledge = loadKnowledgeMeta(segment.getKnowledgeId(), tenantId);
        if (knowledge == null) {
            log.warn("[doIndex][跳过：知识库不存在或无权限元数据] segmentId={} knowledgeId={} tenant={}",
                    segment.getId(), segment.getKnowledgeId(), tenantId);
            return;
        }
        Map<String, Object> doc = new HashMap<>();
        doc.put("content", segment.getContent());
        doc.put("tenant_id", tenantId);
        doc.put("knowledge_id", segment.getKnowledgeId());
        doc.put("doc_id", segment.getDocumentId());
        doc.put("chunk_id", segment.getId());
        doc.put("dept_all", knowledge.get("dept_all"));
        doc.put("dept_ids", knowledge.get("dept_ids"));
        doc.put("permission_version", knowledge.get("permission_version"));
        doc.put("status", segment.getStatus());
        Request request = new Request("PUT", "/" + indexName + "/_doc/" + segment.getId());
        request.setEntity(new StringEntity(cn.hutool.json.JSONUtil.toJsonStr(doc), ContentType.APPLICATION_JSON));
        restClient.performRequest(request);
    }

    /** 真实权限元数据（无缓存，按请求读库） */
    private Map<String, Object> loadKnowledgeMeta(Long knowledgeId, Long tenantId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT dept_scope_mode, perm_version FROM ai_knowledge "
                        + "WHERE id = ? AND tenant_id = ? AND deleted = 0", knowledgeId, tenantId);
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> row = rows.get(0);
        boolean deptAll = "ALL".equalsIgnoreCase(String.valueOf(row.get("dept_scope_mode")));
        List<Long> deptIds = deptAll ? List.of() : jdbcTemplate.queryForList(
                "SELECT dept_id FROM ai_knowledge_dept WHERE knowledge_id = ? AND tenant_id = ? AND deleted = 0",
                Long.class, knowledgeId, tenantId);
        Map<String, Object> meta = new HashMap<>();
        meta.put("dept_all", deptAll);
        meta.put("dept_ids", deptIds);
        meta.put("permission_version", row.get("perm_version"));
        return meta;
    }

    @Scheduled(fixedDelay = 30000L)
    public void flushRetryQueue() {
        if (!isAvailable() || retryQueue.isEmpty()) {
            return;
        }
        int size = retryQueue.size();
        for (int i = 0; i < size; i++) {
            AiKnowledgeSegmentDO segment = retryQueue.poll();
            if (segment == null) {
                continue;
            }
            try {
                doIndex(readTarget, 1L, segment);
            } catch (Exception ex) {
                retryQueue.offer(segment);
                log.error("[flushRetryQueue][ES 重试仍失败，保留队列] segmentId={} pending={}",
                        segment.getId(), retryQueue.size());
            }
        }
    }

    /** 全量重建到指定索引（迁移用） */
    public int rebuild(String indexName, List<AiKnowledgeSegmentDO> segments, Long tenantId) {
        int ok = 0;
        for (AiKnowledgeSegmentDO segment : segments) {
            try {
                doIndex(indexName, tenantId, segment);
                ok++;
            } catch (Exception ex) {
                log.error("[rebuild][ES 灌入失败] segmentId={} err={}", segment.getId(), ex.toString());
            }
        }
        return ok;
    }

    /** 查询：强制 tenant/knowledge/部门/版本过滤，条件来自统一 filter builder */
    public List<Long> search(String query, KnowledgeFilter filter, int topK) throws Exception {
        if (!isAvailable()) {
            throw new RetrievalEngineException(RetrievalInfraCode.INFRA_UNAVAILABLE,
                    "ES client not ready, target=" + readTarget);
        }
        return searchInIndex(readTarget, query, filter, topK);
    }

    /** 指定索引查询（迁移校验/一致性用例用） */
    public List<Long> searchInIndex(String indexName, String query, KnowledgeFilter filter, int topK)
            throws Exception {
        String body = "{\"size\":" + topK + ",\"query\":{\"bool\":{"
                + "\"must\":[{\"match\":{\"content\":\"" + escape(query) + "\"}}],"
                + "\"filter\":[" + filterElements(filter) + ","
                + "{\"term\":{\"status\":0}}]}}}";
        Request request = new Request("POST", "/" + indexName + "/_search");
        request.setEntity(new StringEntity(body, ContentType.APPLICATION_JSON));
        String response = EntityUtils.toString(restClient.performRequest(request).getEntity());
        com.fasterxml.jackson.databind.JsonNode root =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(response);
        com.fasterxml.jackson.databind.JsonNode hitsNode = root.path("hits").path("hits");
        if (hitsNode.isMissingNode()) {
            throw new RetrievalEngineException(RetrievalInfraCode.ENGINE_EMPTY_RESPONSE,
                    "ES response missing hits.hits node");
        }
        List<Long> ids = new ArrayList<>();
        for (com.fasterxml.jackson.databind.JsonNode hit : hitsNode) {
            ids.add(Long.valueOf(hit.path("_id").asText()));
        }
        return ids;
    }

    /** 统计某索引文档数（迁移校验用） */
    public long count(String indexName) throws Exception {
        Request request = new Request("GET", "/" + indexName + "/_count");
        String body = EntityUtils.toString(restClient.performRequest(request).getEntity());
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).path("count").asLong();
    }

    /** 原子切换别名：一次性 remove 旧、add 新；旧索引保留不删（可回滚） */
    public void switchAlias(String alias, String newIndex, String oldIndex) throws Exception {
        StringBuilder actions = new StringBuilder("{\"actions\":[");
        if (oldIndex != null && !oldIndex.isBlank()) {
            actions.append("{\"remove\":{\"index\":\"").append(oldIndex).append("\",\"alias\":\"")
                    .append(alias).append("\"}},");
        }
        actions.append("{\"add\":{\"index\":\"").append(newIndex).append("\",\"alias\":\"")
                .append(alias).append("\"}}]}");
        Request request = new Request("POST", "/_aliases");
        request.setEntity(new StringEntity(actions.toString(), ContentType.APPLICATION_JSON));
        restClient.performRequest(request);
        readTarget = alias;
        log.info("[switchAlias] alias={} new={} old={}", alias, newIndex, oldIndex);
    }

    public Set<Long> querySegmentIds(Long tenantId, Long knowledgeId) {
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT id FROM ai_knowledge_segment "
                        + "WHERE tenant_id = ? AND knowledge_id = ? AND deleted = 0 AND status = 0",
                Long.class, tenantId, knowledgeId);
        return new LinkedHashSet<>(ids);
    }

    /** 取出翻译器输出中的内层过滤元素（去掉最外层 {"bool":{"filter":[ 与 ]}}） */
    static String filterElements(KnowledgeFilter filter) {
        String json = EsFilterTranslator.toJson(filter);
        String marker = "\"filter\":[";
        int start = json.indexOf(marker);
        int end = json.lastIndexOf("]}}");
        return start >= 0 && end > start ? json.substring(start + marker.length(), end) : "";
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}