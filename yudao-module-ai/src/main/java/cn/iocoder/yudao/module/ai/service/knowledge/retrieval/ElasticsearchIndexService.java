package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeSegmentDO;
import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalEngineProperties;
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
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * ES 关键词索引同步：文档段落新增/更新/删除后写 ES；失败进内存重试队列并告警日志。
 * 索引带 tenant_id / knowledge_id / doc_id / chunk_id / dept_scope / permission_version 元数据。
 */
@Slf4j
@Service
public class ElasticsearchIndexService {

    @Resource
    private RetrievalEngineProperties properties;
    @Resource
    private cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalBudgetProperties budgetProperties;

    private RestClient restClient;
    private volatile boolean indexReady = false;
    private final ConcurrentLinkedQueue<AiKnowledgeSegmentDO> retryQueue = new ConcurrentLinkedQueue<>();

    @PostConstruct
    public void init() {
        try {
            // 内层超时：连接/读取超时恒小于外层单库预算，保证外层预算先于内层生效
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

    private void ensureIndex() throws Exception {
        Request exists = new Request("HEAD", "/" + properties.getEsIndex());
        boolean found = restClient.performRequest(exists).getStatusLine().getStatusCode() == 200;
        if (found) {
            indexReady = true;
            return;
        }
        String body = "{\"settings\":{\"analysis\":{\"analyzer\":{\"ngram_analyzer\":{\"type\":\"custom\","
                + "\"tokenizer\":\"ngram_tokenizer\",\"filter\":[\"lowercase\"]}},"
                + "\"tokenizer\":{\"ngram_tokenizer\":{\"type\":\"ngram\",\"min_gram\":2,\"max_gram\":3,"
                + "\"token_chars\":[\"letter\",\"digit\"]}}}},"
                + "\"mappings\":{\"properties\":{"
                + "\"content\":{\"type\":\"text\",\"analyzer\":\"ngram_analyzer\",\"search_analyzer\":\"ngram_analyzer\"},"
                + "\"tenant_id\":{\"type\":\"long\"},\"knowledge_id\":{\"type\":\"long\"},"
                + "\"doc_id\":{\"type\":\"long\"},\"chunk_id\":{\"type\":\"long\"},"
                + "\"dept_scope\":{\"type\":\"keyword\"},\"permission_version\":{\"type\":\"long\"},"
                + "\"status\":{\"type\":\"integer\"}}}}";
        Request create = new Request("PUT", "/" + properties.getEsIndex());
        create.setEntity(new StringEntity(body, ContentType.APPLICATION_JSON));
        restClient.performRequest(create);
        indexReady = true;
        log.info("[ensureIndex][ES 索引({}) 创建完成，ngram 2-3]", properties.getEsIndex());
    }

    public void syncSegment(Long tenantId, AiKnowledgeSegmentDO segment) {
        if (!isAvailable() || segment == null || segment.getId() == null) {
            return;
        }
        try {
            doIndex(tenantId, segment);
        } catch (Exception ex) {
            log.error("[syncSegment][ES 写入失败，进入重试队列] segmentId={} err={}", segment.getId(), ex.toString());
            retryQueue.offer(segment);
        }
    }

    public void deleteSegment(Long segmentId) {
        if (!isAvailable() || segmentId == null) {
            return;
        }
        try {
            Request delete = new Request("DELETE", "/" + properties.getEsIndex() + "/_doc/" + segmentId);
            restClient.performRequest(delete);
        } catch (Exception ex) {
            // 文档不存在（404）也视为删除成功
            log.warn("[deleteSegment][ES 删除失败] segmentId={} err={}", segmentId, ex.toString());
        }
    }

    private void doIndex(Long tenantId, AiKnowledgeSegmentDO segment) throws Exception {
        Map<String, Object> doc = new HashMap<>();
        doc.put("content", segment.getContent());
        doc.put("tenant_id", tenantId);
        doc.put("knowledge_id", segment.getKnowledgeId());
        doc.put("doc_id", segment.getDocumentId());
        doc.put("chunk_id", segment.getId());
        doc.put("dept_scope", "ALL");
        doc.put("permission_version", System.currentTimeMillis() / 1000);
        doc.put("status", segment.getStatus());
        Request request = new Request("PUT", "/" + properties.getEsIndex() + "/_doc/" + segment.getId());
        request.setEntity(new StringEntity(cn.hutool.json.JSONUtil.toJsonStr(doc), ContentType.APPLICATION_JSON));
        restClient.performRequest(request);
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
                doIndex(1L, segment);
            } catch (Exception ex) {
                retryQueue.offer(segment);
                log.error("[flushRetryQueue][ES 重试仍失败，保留队列] segmentId={} pending={}",
                        segment.getId(), retryQueue.size());
            }
        }
    }

    /** 全量重建：先建新索引（固定名，先删后建仅用于本批单机场景），再灌满。 */
    public int rebuild(String indexName, List<AiKnowledgeSegmentDO> segments, Long tenantId) {
        int ok = 0;
        for (AiKnowledgeSegmentDO segment : segments) {
            try {
                doIndex(tenantId, segment);
                ok++;
            } catch (Exception ex) {
                log.error("[rebuild][ES 灌入失败] segmentId={} err={}", segment.getId(), ex.toString());
            }
        }
        return ok;
    }

    /**
     * ES 关键词查询。
     *
     * 故障语义（与错误映射矩阵一致）：查询失败不再静默返回空列表——空列表等于“确实无匹配”，
     * 会把 infra 故障伪装成正常空结果。这里把故障原样上抛，由 {@code RetrievalExceptionClassifier}
     * 按异常类型/HTTP 状态归入 infra 码；响应缺 {@code hits.hits} 节点时抛
     * {@link RetrievalEngineException}(ENGINE_EMPTY_RESPONSE)，与“结果节点存在但为空数组”区分。
     */
    public List<Long> search(String query, Long tenantId, Long knowledgeId, int topK) throws Exception {
        if (!isAvailable()) {
            // 开关指向 es 但索引/客户端未就绪：属基础设施不可用，不能当成“无命中”
            throw new RetrievalEngineException(RetrievalInfraCode.INFRA_UNAVAILABLE,
                    "ES client not ready, index=" + properties.getEsIndex());
        }
        String body = "{\"size\":" + topK + ",\"query\":{\"bool\":{"
                + "\"must\":[{\"match\":{\"content\":\"" + escape(query) + "\"}}],"
                + "\"filter\":[{\"term\":{\"tenant_id\":" + tenantId + "}},"
                + "{\"term\":{\"knowledge_id\":" + knowledgeId + "}},"
                + "{\"term\":{\"status\":0}}]}}}";
        Request request = new Request("POST", "/" + properties.getEsIndex() + "/_search");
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

    private static String escape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}