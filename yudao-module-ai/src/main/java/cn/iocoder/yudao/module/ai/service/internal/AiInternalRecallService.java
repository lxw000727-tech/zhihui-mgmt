package cn.iocoder.yudao.module.ai.service.internal;

import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.controller.admin.internal.vo.AiInternalVOs;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeService;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.DualRouteRecall;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRecallOrchestrator;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRoutes;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RecallTarget;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalHit;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RrfFusionService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import com.alibaba.cloud.ai.dashscope.rerank.DashScopeRerankOptions;
import com.alibaba.cloud.ai.model.RerankModel;
import com.alibaba.cloud.ai.model.RerankRequest;
import com.alibaba.cloud.ai.model.RerankResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 内部召回端点服务（阶段三第 9 部分，方案 A 硬条件 1）。
 *
 * <p>返回**双路原始候选**（每路 topK=20，含 ID/分数/名次/正文），
 * <b>不做 RRF、不做 rerank、不截 top5</b>——融合与重排在 Python 侧完成。
 *
 * <p>{@code includeStages=true} 时额外返回 Java 侧的 RRF 顺序与 rerank 前 5，
 * 仅用于「三层对齐」对账；生产编排不使用它。
 *
 * @author 智慧管理平台
 */
@Slf4j
@Service
public class AiInternalRecallService {

    /** 与 AiKnowledgeSegmentServiceImpl 同值：rerank 候选放大系数 */
    private static final int RERANK_RETRIEVAL_FACTOR = 4;

    @Resource
    private AiKnowledgeService knowledgeService;
    @Resource
    private KnowledgeRecallOrchestrator recallOrchestrator;
    @Resource
    private RrfFusionService rrfFusionService;
    @Resource
    private AiModelService modelService;
    @Resource
    private JdbcTemplate jdbcTemplate;

    public AiInternalVOs.RecallResp recall(List<Long> knowledgeIds, String content,
                                           int topKPerRoute, boolean includeStages) {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        AiInternalVOs.RecallResp resp = new AiInternalVOs.RecallResp();
        resp.setRoutes(new ArrayList<>());
        resp.setExcludedKnowledgeIds(new ArrayList<>());

        // 1) 解析候选库：不存在/停用 → 记入 excluded（静默剔除，与 ISSUE-107 同口径）
        List<AiKnowledgeDO> knowledges = new ArrayList<>();
        for (Long knowledgeId : new LinkedHashSet<>(knowledgeIds)) {
            AiKnowledgeDO knowledge = knowledgeService.getKnowledge(knowledgeId);
            if (knowledge == null || !CommonStatusEnum.isEnable(knowledge.getStatus())) {
                resp.getExcludedKnowledgeIds().add(knowledgeId);
                continue;
            }
            knowledges.add(knowledge);
        }
        if (knowledges.isEmpty()) {
            resp.setOutcome(Map.of("state", "DENY", "reason", "NO_AUTHORIZED_KNOWLEDGE"));
            return resp;
        }

        // 2) 双路召回（授权在编排器内完成；排除项计入 outcome）
        List<RecallTarget> targets = new ArrayList<>(knowledges.size());
        for (AiKnowledgeDO knowledge : knowledges) {
            targets.add(new RecallTarget(knowledge, topKPerRoute));
        }
        DualRouteRecall recall = recallOrchestrator.recall(targets, content, null);

        // 3) 收集所有 segmentId 并批量取正文（显式 tenant_id）
        Set<Long> segmentIds = new LinkedHashSet<>();
        for (KnowledgeRoutes routes : recall.routes().values()) {
            if (routes.vector() != null) {
                routes.vector().hits().forEach(h -> segmentIds.add(h.segmentId()));
            }
            if (routes.keyword() != null) {
                routes.keyword().hits().forEach(h -> segmentIds.add(h.segmentId()));
            }
        }
        Map<Long, String> contentMap = loadContents(tenantId, segmentIds);

        // 4) 导出原始候选（不融合）
        for (Map.Entry<Long, KnowledgeRoutes> entry : recall.routes().entrySet()) {
            AiInternalVOs.KnowledgeRoutes out = new AiInternalVOs.KnowledgeRoutes();
            out.setKnowledgeId(entry.getKey());
            out.setKeyword(toHits(entry.getValue().keyword(), contentMap));
            out.setVector(toHits(entry.getValue().vector(), contentMap));
            resp.getRoutes().add(out);
        }
        Map<String, Object> outcome = new LinkedHashMap<>();
        outcome.put("hasFailure", recall.outcome().hasFailure());
        outcome.put("retryable", recall.outcome().retryable());
        resp.setOutcome(outcome);

        // 5) 可选：Java 侧基准（仅供对账）
        if (includeStages) {
            resp.setStages(buildStages(recall, content, topKPerRoute));
        }
        return resp;
    }

    private List<AiInternalVOs.Hit> toHits(cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RouteResult route,
                                           Map<Long, String> contentMap) {
        List<AiInternalVOs.Hit> hits = new ArrayList<>();
        if (route == null || route.hits() == null) {
            return hits;
        }
        for (RetrievalHit hit : route.hits()) {
            AiInternalVOs.Hit out = new AiInternalVOs.Hit();
            out.setSegmentId(hit.segmentId());
            out.setScore(hit.score());
            out.setRank(hit.rank());
            out.setRoute(hit.route());
            out.setContent(contentMap.get(hit.segmentId()));
            hits.add(out);
        }
        return hits;
    }

    private Map<Long, String> loadContents(Long tenantId, Collection<Long> segmentIds) {
        if (CollUtil.isEmpty(segmentIds)) {
            return Map.of();
        }
        String placeholders = String.join(",", Collections.nCopies(segmentIds.size(), "?"));
        List<Object> args = new ArrayList<>(segmentIds);
        args.add(0, tenantId);
        Map<Long, String> result = new HashMap<>();
        jdbcTemplate.query("SELECT id, content FROM ai_knowledge_segment WHERE tenant_id = ? AND deleted = 0 "
                        + "AND id IN (" + placeholders + ")",
                rs -> {
                    result.put(rs.getLong("id"), rs.getString("content"));
                }, args.toArray());
        return result;
    }

    /**
     * Java 侧基准：逐库 RRF（k=60）后顺序 + rerank 后前 topK。
     * 仅用于三层对齐，生产编排不依赖。
     */
    private List<AiInternalVOs.StageResult> buildStages(DualRouteRecall recall, String content, int topK) {
        List<AiInternalVOs.StageResult> stages = new ArrayList<>();
        AiModelDO rerankConfig = null;
        RerankModel rerankModel = null;
        try {
            rerankConfig = modelService.getEnabledRerankModel();
            if (rerankConfig != null) {
                rerankModel = modelService.getRerankModel(rerankConfig);
            }
        } catch (Exception ex) {
            log.warn("[internal-recall][rerank 配置不可用，跳过 rerank 基准] {}", ex.toString());
        }
        int candidateK = rerankModel != null ? topK * RERANK_RETRIEVAL_FACTOR : topK;

        for (Map.Entry<Long, KnowledgeRoutes> entry : recall.routes().entrySet()) {
            List<RetrievalHit> vectorHits = entry.getValue().vector() == null
                    ? List.of() : entry.getValue().vector().hits();
            List<RetrievalHit> keywordHits = entry.getValue().keyword() == null
                    ? List.of() : entry.getValue().keyword().hits();
            AiInternalVOs.StageResult stage = new AiInternalVOs.StageResult();
            stage.setKnowledgeId(entry.getKey());
            List<RetrievalHit> fused = rrfFusionService.fuse(vectorHits, keywordHits, candidateK);
            stage.setRrfOrder(fused.stream().map(RetrievalHit::segmentId).toList());
            stage.setRerankTop(stage.getRrfOrder());

            if (rerankModel != null && !fused.isEmpty()) {
                Map<Long, String> contentMap = loadContents(TenantContextHolder.getRequiredTenantId(),
                        fused.stream().map(RetrievalHit::segmentId).toList());
                List<Document> candidates = new ArrayList<>();
                for (RetrievalHit hit : fused) {
                    String text = contentMap.get(hit.segmentId());
                    if (text == null) {
                        continue;
                    }
                    candidates.add(Document.builder().id(String.valueOf(hit.segmentId())).text(text)
                            .score(hit.score()).build());
                }
                try {
                    RerankResponse rerankResponse = rerankModel.call(new RerankRequest(content, candidates,
                            DashScopeRerankOptions.builder()
                                    .withTopN(topK).withModel(rerankConfig.getModel()).build()));
                    List<Long> top = new ArrayList<>();
                    rerankResponse.getResults().forEach(result -> {
                        if (result.getOutput() != null && result.getOutput().getId() != null) {
                            top.add(Long.parseLong(result.getOutput().getId()));
                        }
                    });
                    if (!top.isEmpty()) {
                        stage.setRerankTop(top);
                    }
                } catch (Exception ex) {
                    log.warn("[internal-recall][rerank 基准失败，沿用 RRF 顺序] {}", ex.toString());
                }
            }
            stages.add(stage);
        }
        return stages;
    }

}