package cn.iocoder.yudao.module.ai.service.knowledge;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeSegmentDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeSegmentMapper;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import com.alibaba.cloud.ai.document.DocumentWithScore;
import com.alibaba.cloud.ai.model.RerankModel;
import com.alibaba.cloud.ai.model.RerankResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * L194：知识库重排接线（反事实顺序 + 降级兜底）
 */
class AiKnowledgeRerankTest extends BaseMockitoUnitTest {

    private static final Long KNOWLEDGE_ID = 3L;

    @InjectMocks
    private AiKnowledgeSegmentServiceImpl service;

    @Mock
    private AiKnowledgeService knowledgeService;
    @Mock
    private AiKnowledgeSegmentMapper segmentMapper;
    @Mock
    private AiModelService modelService;
    @Mock
    private VectorStore vectorStore;
    @Mock
    private RerankModel rerankModel;

    private AiKnowledgeDO knowledge;
    private Document docA;
    private Document docB;
    private Document docC;

    @BeforeEach
    void setUp() {
        knowledge = new AiKnowledgeDO().setId(KNOWLEDGE_ID).setTopK(3).setSimilarityThreshold(0.5)
                .setEmbeddingModelId(1L);
        lenient().when(knowledgeService.validateKnowledgeExists(KNOWLEDGE_ID)).thenReturn(knowledge);
        lenient().when(modelService.getOrCreateVectorStore(eq(1L), any())).thenReturn(vectorStore);
        AiModelDO config = new AiModelDO().setId(8L).setModel("gte-rerank-v2");
        lenient().when(modelService.getEnabledRerankModel()).thenReturn(config);
        lenient().when(modelService.getRerankModel(config)).thenReturn(rerankModel);

        docA = Document.builder().id("a").text("A").score(0.9).build();
        docB = Document.builder().id("b").text("B").score(0.8).build();
        docC = Document.builder().id("c").text("C").score(0.7).build();
        lenient().when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of(docA, docB, docC));
        lenient().when(segmentMapper.selectListByVectorIds(anyList())).thenReturn(List.of(
                new AiKnowledgeSegmentDO().setId(1L).setVectorId("a"),
                new AiKnowledgeSegmentDO().setId(2L).setVectorId("b"),
                new AiKnowledgeSegmentDO().setId(3L).setVectorId("c")));
    }

    @Test
    @DisplayName("反事实：stub 重排反转顺序，最终结果跟随重排后的 C,B,A")
    void testRerankOrderActuallyApplied() {
        when(rerankModel.call(any())).thenReturn(new RerankResponse(List.of(
                withScore(docC, 0.9), withScore(docB, 0.8), withScore(docA, 0.7))));

        var result = service.searchKnowledgeSegment(request());

        assertEquals(3, result.size());
        assertEquals(3L, result.get(0).getId());
        assertEquals(2L, result.get(1).getId());
        assertEquals(1L, result.get(2).getId());
    }

    @Test
    @DisplayName("降级：重排抛异常时返回向量原序 A,B,C，且不抛错")
    void testRerankFailureFallsBackToVectorOrder() {
        when(rerankModel.call(any())).thenThrow(new RuntimeException("rerank timeout"));

        var result = assertDoesNotThrow(() -> service.searchKnowledgeSegment(request()));

        assertEquals(3, result.size());
        assertEquals(1L, result.get(0).getId());
        assertEquals(2L, result.get(1).getId());
        assertEquals(3L, result.get(2).getId());
    }

    private static cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchReqBO request() {
        var bo = new cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchReqBO();
        bo.setKnowledgeId(KNOWLEDGE_ID);
        bo.setContent("测试问题");
        return bo;
    }

    private static DocumentWithScore withScore(Document document, double score) {
        DocumentWithScore result = new DocumentWithScore();
        // DashScope 的 output 文档保留原向量分，重排分只在 DocumentWithScore.score 上
        result.setDocument(document);
        result.setScore(score);
        return result;
    }
}