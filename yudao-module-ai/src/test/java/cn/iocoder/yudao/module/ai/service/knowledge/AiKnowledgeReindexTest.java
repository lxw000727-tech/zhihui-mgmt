package cn.iocoder.yudao.module.ai.service.knowledge;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeSegmentDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeSegmentMapper;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 步骤3：全量重嵌先建新向量再删旧向量，重建期间可检索；回写模型/版本
 */
class AiKnowledgeReindexTest extends BaseMockitoUnitTest {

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

    @BeforeEach
    void setUp() {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(3L).setEmbeddingModelId(1L)
                .setEmbeddingModel("text-embedding-v3");
        when(knowledgeService.validateKnowledgeExists(3L)).thenReturn(knowledge);
        when(modelService.getOrCreateVectorStore(eq(1L), any())).thenReturn(vectorStore);
        when(modelService.getModel(1L)).thenReturn(new AiModelDO().setId(3L).setModel("text-embedding-v3"));
    }

    @Test
    @DisplayName("重嵌顺序：add 新向量 → update vectorId/模型/版本 → delete 旧向量")
    void testReindexAddBeforeDelete() {
        AiKnowledgeSegmentDO segment = new AiKnowledgeSegmentDO().setId(241L).setKnowledgeId(3L)
                .setDocumentId(28L).setContent("销售订单录入规范").setVectorId("old-vector");
        when(segmentMapper.selectListByKnowledgeIdAndStatus(3L, 0)).thenReturn(List.of(segment));

        service.reindexKnowledgeSegmentByKnowledgeId(3L);

        InOrder order = inOrder(vectorStore, segmentMapper);
        order.verify(vectorStore).add(anyList());
        order.verify(segmentMapper).updateById(argThat((AiKnowledgeSegmentDO update) ->
                "241".equals(String.valueOf(update.getId()))
                        && update.getVectorId() != null && !"old-vector".equals(update.getVectorId())
                        && "text-embedding-v3".equals(update.getEmbeddingModel())
                        && "3".equals(update.getEmbeddingVersion())));
        order.verify(vectorStore).delete(List.of("old-vector"));
    }
}