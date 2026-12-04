package cn.iocoder.yudao.module.ai.service.knowledge;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeSegmentDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeSegmentMapper;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentRecallRespBO;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.DualRouteRecall;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRecallOrchestrator;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRoutes;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalHit;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalOutcome;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RouteResult;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RrfFusionService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import com.alibaba.cloud.ai.document.DocumentWithScore;
import com.alibaba.cloud.ai.model.RerankModel;
import com.alibaba.cloud.ai.model.RerankResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * L194 + 双路：融合后重排接线（反事实顺序 + 降级兜底）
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
    private RrfFusionService rrfFusionService;
    @Mock
    private KnowledgeRecallOrchestrator recallOrchestrator;
    @Mock
    private RerankModel rerankModel;
    @Mock
    private cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeSecurityMetrics securityMetrics;

    private AiKnowledgeDO knowledge;
    private Document docA;
    private Document docB;
    private Document docC;

    @BeforeEach
    void setUp() {
        knowledge = new AiKnowledgeDO().setId(KNOWLEDGE_ID).setTopK(3).setSimilarityThreshold(0.5)
                .setEmbeddingModelId(1L).setDeptScopeMode("ALL").setPermVersion(1L).setIndexedPermVersion(1L);
        lenient().when(knowledgeService.validateKnowledgeExists(KNOWLEDGE_ID)).thenReturn(knowledge);
        AiModelDO config = new AiModelDO().setId(8L).setModel("gte-rerank-v2");
        lenient().when(modelService.getEnabledRerankModel()).thenReturn(config);
        lenient().when(modelService.getRerankModel(config)).thenReturn(rerankModel);

        // 编排器返回：向量 3 条命中、关键词空
        lenient().when(recallOrchestrator.recall(anyList(), anyString(), anyString())).thenReturn(new DualRouteRecall(
                Map.of(KNOWLEDGE_ID, new KnowledgeRoutes(
                        RouteResult.ok(List.of(
                                new RetrievalHit(1L, 0.9, 1, "VECTOR"),
                                new RetrievalHit(2L, 0.8, 2, "VECTOR"),
                                new RetrievalHit(3L, 0.7, 3, "VECTOR"))),
                        RouteResult.ok(List.of()))),
                new RetrievalOutcome()));

        lenient().when(rrfFusionService.fuse(anyList(), anyList(), anyInt())).thenReturn(List.of(
                new RetrievalHit(1L, 0.016, 1, "RRF"),
                new RetrievalHit(2L, 0.015, 2, "RRF"),
                new RetrievalHit(3L, 0.014, 3, "RRF")));
        lenient().when(segmentMapper.selectByIds(any())).thenReturn(List.of(
                new AiKnowledgeSegmentDO().setId(1L).setContent("A"),
                new AiKnowledgeSegmentDO().setId(2L).setContent("B"),
                new AiKnowledgeSegmentDO().setId(3L).setContent("C")));

        docA = Document.builder().id("1").text("A").score(0.9).build();
        docB = Document.builder().id("2").text("B").score(0.8).build();
        docC = Document.builder().id("3").text("C").score(0.7).build();
    }

    @Test
    @DisplayName("反事实：stub 重排反转顺序，最终结果跟随重排后的 C,B,A")
    void testRerankOrderActuallyApplied() {
        when(rerankModel.call(any())).thenReturn(new RerankResponse(List.of(
                withScore(docC, 0.9), withScore(docB, 0.8), withScore(docA, 0.7))));

        List<cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchRespBO> result =
                service.searchKnowledgeSegment(request()).getSegments();

        assertEquals(3, result.size());
        assertEquals(3L, result.get(0).getId());
        assertEquals(2L, result.get(1).getId());
        assertEquals(1L, result.get(2).getId());
    }

    @Test
    @DisplayName("降级：重排抛异常时返回融合原序 A,B,C，且不抛错")
    void testRerankFailureFallsBackToFusedOrder() {
        when(rerankModel.call(any())).thenThrow(new RuntimeException("rerank timeout"));

        AiKnowledgeSegmentRecallRespBO recall = assertDoesNotThrow(() -> service.searchKnowledgeSegment(request()));
        List<cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchRespBO> result = recall.getSegments();

        assertEquals(3, result.size());
        assertEquals(1L, result.get(0).getId());
        assertEquals(2L, result.get(1).getId());
        assertEquals(3L, result.get(2).getId());
        assertFalse(recall.isIncomplete(), "重排失败属增强项降级，不置 incomplete");
    }

    private static cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchReqBO request() {
        var bo = new cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchReqBO();
        bo.setKnowledgeId(KNOWLEDGE_ID);
        bo.setContent("测试问题");
        return bo;
    }

    private static DocumentWithScore withScore(Document document, double score) {
        DocumentWithScore result = new DocumentWithScore();
        result.setDocument(document);
        result.setScore(score);
        return result;
    }
}