package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import jakarta.annotation.Resource;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 向量路：沿用原向量召回，阈值只作用于本路（L194 口径不变）。
 */
@lombok.extern.slf4j.Slf4j
@Service
public class VectorRetrievalService implements RetrievalService {

    private static final String META_KNOWLEDGE_ID = "knowledgeId";
    private static final String META_SEGMENT_ID = "segmentId";

    private static final Map<String, Class<?>> METADATA_TYPES = Map.of(
            META_KNOWLEDGE_ID, String.class,
            "documentId", String.class,
            META_SEGMENT_ID, String.class);

    @Resource
    private AiModelService modelService;
    @Resource
    private cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService knowledgePermissionService;

    @Override
    public List<RetrievalHit> retrieve(AiKnowledgeDO knowledge, String query, int topK) {
        try {
            return doRetrieve(knowledge, query, topK);
        } catch (Exception ex) {
            if (RetrievalExceptionClassifier.isInfrastructure(ex)) {
                log.error("[retrieve][VECTOR][单库基础设施失败，已隔离] knowledge={} err={}",
                        knowledge != null ? knowledge.getId() : null, ex.toString());
                RetrievalDegradationContext.markIncomplete();
                return List.of();
            }
            throw ex;
        }
    }

    private List<RetrievalHit> doRetrieve(AiKnowledgeDO knowledge, String query, int topK) {
        cn.iocoder.yudao.framework.security.core.LoginUser loginUser =
                cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUser();
        if (loginUser == null) {
            return List.of();
        }
        try {
            knowledgePermissionService.checkAndBuild(knowledge, loginUser);
        } catch (cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException
                 | cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterVersionException ex) {
            return List.of();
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
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }
        List<RetrievalHit> hits = new ArrayList<>(documents.size());
        java.util.Set<Long> seen = new java.util.HashSet<>();
        int rank = 1;
        for (Document document : documents) {
            Long segmentId = parseSegmentId(document);
            if (segmentId == null || !seen.add(segmentId)) {
                continue;
            }
            double score = document.getScore() != null ? document.getScore() : 0D;
            hits.add(new RetrievalHit(segmentId, score, rank++, route()));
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