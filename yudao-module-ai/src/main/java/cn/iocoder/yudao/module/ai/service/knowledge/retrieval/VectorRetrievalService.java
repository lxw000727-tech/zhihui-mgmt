package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import jakarta.annotation.Resource;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 向量路：沿用原向量召回，阈值只作用于本路（L194 口径不变）。
 */
@Service
public class VectorRetrievalService extends AbstractRetrievalService {

    private static final String META_KNOWLEDGE_ID = "knowledgeId";
    private static final String META_SEGMENT_ID = "segmentId";

    private static final Map<String, Class<?>> METADATA_TYPES = Map.of(
            META_KNOWLEDGE_ID, String.class,
            "documentId", String.class,
            META_SEGMENT_ID, String.class);

    @Resource
    private AiModelService modelService;
    @Resource
    private NativeMilvusRetrievalService nativeMilvusRetrievalService;
    @Resource
    private cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalEngineProperties engineProperties;

    @Override
    protected List<RetrievalHit> doRetrieve(AuthorizedKnowledge authorized, String query, int topK)
            throws Exception {
        AiKnowledgeDO knowledge = authorized.knowledge();
        if ("milvus".equalsIgnoreCase(engineProperties.getVectorBackend())) {
            // 原生 Milvus：失败按 INFRA 契约上抛，**不回退** simple/框架封装
            return nativeMilvusRetrievalService.search(authorized, query, topK);
        }
        VectorStore vectorStore = modelService.getOrCreateVectorStore(knowledge.getEmbeddingModelId(), METADATA_TYPES);
        double threshold = knowledge.getSimilarityThreshold() != null ? knowledge.getSimilarityThreshold() : 0D;
        SearchRequest request = SearchRequest.builder()
                .query(query)
                .topK(topK)
                .similarityThreshold(threshold)
                .filterExpression(new FilterExpressionBuilder()
                        .eq(META_KNOWLEDGE_ID, knowledge.getId().toString()).build())
                .build();
        List<Document> documents = vectorStore.similaritySearch(request);
        if (documents == null) {
            // 引擎返回 null（非空列表）：响应契约被破坏，属 infra 而非“无命中”
            throw new RetrievalEngineException(RetrievalInfraCode.ENGINE_EMPTY_RESPONSE,
                    "vector store returned null: " + vectorStore.getClass().getSimpleName());
        }
        if (documents.isEmpty()) {
            return List.of();
        }
        List<RetrievalHit> hits = new ArrayList<>(documents.size());
        Set<Long> seen = new HashSet<>();
        int rank = 1;
        for (Document document : documents) {
            Long segmentId = parseSegmentId(document);
            if (segmentId == null || !seen.add(segmentId)) {
                continue;
            }
            double score = document.getScore() != null ? document.getScore() : 0D;
            hits.add(new RetrievalHit(segmentId, score, rank++, route()));
        }
        if (hits.isEmpty()) {
            // 有返回却无一可解析的 segmentId：元数据契约被破坏，不能当“无命中”
            throw new RetrievalEngineException(RetrievalInfraCode.ENGINE_BAD_RESPONSE,
                    "向量结果缺少合法 segmentId 元数据 count=" + documents.size());
        }
        return hits;
    }

    private static Long parseSegmentId(Document document) {
        Object value = document.getMetadata() != null ? document.getMetadata().get(META_SEGMENT_ID) : null;
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    @Override
    public String route() {
        return "VECTOR";
    }
}
