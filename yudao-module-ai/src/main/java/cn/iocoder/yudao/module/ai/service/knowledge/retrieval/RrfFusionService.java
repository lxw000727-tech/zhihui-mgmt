package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RRF（Reciprocal Rank Fusion）融合：score = Σ 1/(k + rank)，k 默认 60。
 *
 * 只使用两路排名，不混用向量分/全文分，避免量纲不一致；融合后由现有 rerank 统一排序。
 */
@Service
public class RrfFusionService {

    private static final int RRF_K = 60;

    public List<RetrievalHit> fuse(List<RetrievalHit> vectorHits, List<RetrievalHit> keywordHits, int topK) {
        Map<Long, Double> scores = new LinkedHashMap<>();
        accumulate(scores, vectorHits);
        accumulate(scores, keywordHits);
        List<RetrievalHit> fused = new ArrayList<>(scores.size());
        scores.entrySet().stream()
                .sorted(Map.Entry.<Long, Double>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(Math.max(topK, 0))
                .forEach(entry -> fused.add(new RetrievalHit(entry.getKey(), entry.getValue(), 0, "RRF")));
        int rank = 1;
        List<RetrievalHit> ranked = new ArrayList<>(fused.size());
        for (RetrievalHit hit : fused) {
            ranked.add(new RetrievalHit(hit.segmentId(), hit.score(), rank++, "RRF"));
        }
        return ranked;
    }

    private static void accumulate(Map<Long, Double> scores, List<RetrievalHit> hits) {
        if (hits == null) {
            return;
        }
        for (RetrievalHit hit : hits) {
            int rank = hit.rank() > 0 ? hit.rank() : 1;
            scores.merge(hit.segmentId(), 1D / (RRF_K + rank), Double::sum);
        }
    }
}