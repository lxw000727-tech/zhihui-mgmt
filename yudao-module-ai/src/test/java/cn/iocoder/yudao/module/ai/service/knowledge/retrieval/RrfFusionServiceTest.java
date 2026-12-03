package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RRF：按排名融合，双路共同命中的分段排最前
 */
class RrfFusionServiceTest {

    private final RrfFusionService service = new RrfFusionService();

    @Test
    @DisplayName("双路共同命中 B 排第一；仅向量 A 与仅关键词 C 按排名靠后")
    void testFuse() {
        List<RetrievalHit> vector = List.of(
                new RetrievalHit(1L, 0.9, 1, "VECTOR"),
                new RetrievalHit(2L, 0.8, 2, "VECTOR"));
        List<RetrievalHit> keyword = List.of(
                new RetrievalHit(2L, 1.2, 1, "KEYWORD"),
                new RetrievalHit(3L, 0.6, 2, "KEYWORD"));

        List<RetrievalHit> fused = service.fuse(vector, keyword, 10);

        assertEquals(3, fused.size());
        assertEquals(2L, fused.get(0).segmentId());
        assertEquals("RRF", fused.get(0).route());
        assertEquals(1, fused.get(0).rank());
        assertTrue(fused.get(0).score() > fused.get(1).score());
        assertEquals(1L, fused.get(1).segmentId());
        assertEquals(3L, fused.get(2).segmentId());
    }

    @Test
    @DisplayName("空路不参与；topK 截断")
    void testFuseEmptyInputsAndTopK() {
        List<RetrievalHit> fused = service.fuse(List.of(
                new RetrievalHit(1L, 1, 1, "VECTOR"),
                new RetrievalHit(2L, 0.9, 2, "VECTOR")), List.of(), 1);
        assertEquals(1, fused.size());
        assertEquals(1L, fused.get(0).segmentId());
    }
}