package cn.iocoder.yudao.module.ai.service.knowledge;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.collection.ListUtil;
import cn.hutool.core.util.ObjUtil;
import cn.hutool.core.util.StrUtil;

import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.segment.AiKnowledgeSegmentPageReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.segment.AiKnowledgeSegmentProcessRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.segment.AiKnowledgeSegmentSaveReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.segment.AiKnowledgeSegmentUpdateStatusReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDocumentDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeSegmentDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeSegmentMapper;
import cn.iocoder.yudao.module.ai.enums.AiDocumentSplitStrategyEnum;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentRecallRespBO;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchReqBO;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchRespBO;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.DualRouteRecall;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRecallOrchestrator;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KnowledgeRoutes;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RecallTarget;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalHit;
import cn.iocoder.yudao.module.ai.service.knowledge.splitter.MarkdownQaSplitter;
import cn.iocoder.yudao.module.ai.service.knowledge.splitter.SemanticTextSplitter;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import com.alibaba.cloud.ai.dashscope.rerank.DashScopeRerankOptions;
import com.alibaba.cloud.ai.model.RerankModel;
import com.alibaba.cloud.ai.model.RerankRequest;
import com.alibaba.cloud.ai.model.RerankResponse;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.tokenizer.TokenCountEstimator;
import org.springframework.ai.transformer.splitter.TextSplitter;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.*;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertList;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertMap;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.*;

/**
 * AI 知识库分片 Service 实现类
 *
 * @author xiaoxin
 */
@Service
@Slf4j
public class AiKnowledgeSegmentServiceImpl implements AiKnowledgeSegmentService {

    private static final String VECTOR_STORE_METADATA_KNOWLEDGE_ID = "knowledgeId";
    private static final String VECTOR_STORE_METADATA_DOCUMENT_ID = "documentId";
    private static final String VECTOR_STORE_METADATA_SEGMENT_ID = "segmentId";

    private static final Map<String, Class<?>> VECTOR_STORE_METADATA_TYPES = Map.of(
            VECTOR_STORE_METADATA_KNOWLEDGE_ID, String.class,
            VECTOR_STORE_METADATA_DOCUMENT_ID, String.class,
            VECTOR_STORE_METADATA_SEGMENT_ID, String.class);

    /**
     * Rerank 在向量检索时，检索数量 * 该系数，目的是为了提升 Rerank 的效果
     */
    private static final Integer RERANK_RETRIEVAL_FACTOR = 4;

    @Resource
    private AiKnowledgeSegmentMapper segmentMapper;

    @Resource
    private AiKnowledgeService knowledgeService;
    @Resource
    @Lazy // 延迟加载，避免循环依赖
    private AiKnowledgeDocumentService knowledgeDocumentService;
    @Resource
    private AiModelService modelService;
    @Resource
    private cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RrfFusionService rrfFusionService;
    @Resource
    private KnowledgeRecallOrchestrator recallOrchestrator;
    @Resource
    private cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeSecurityMetrics securityMetrics;
    @jakarta.annotation.Resource
    private cn.iocoder.yudao.module.ai.service.knowledge.retrieval.ElasticsearchIndexService elasticsearchIndexService;
    /** 阶段二第 3 部分：分段变更事件（ES / 原生 Milvus 走 MQ 增量同步） */
    @jakarta.annotation.Resource
    private cn.iocoder.yudao.module.ai.service.knowledge.retrieval.KbSegmentSyncEventPublisher kbSegmentSyncEventPublisher;
    /** ISSUE-107：候选库服务端按权限枚举 */
    @jakarta.annotation.Resource
    private cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService knowledgePermissionService;

    @Resource
    private TokenCountEstimator tokenCountEstimator;

    @Override
    public PageResult<AiKnowledgeSegmentDO> getKnowledgeSegmentPage(AiKnowledgeSegmentPageReqVO pageReqVO) {
        return segmentMapper.selectPage(pageReqVO);
    }

    @Override
    public void createKnowledgeSegmentBySplitContent(Long documentId, String content) {
        // 1. 校验
        AiKnowledgeDocumentDO documentDO = knowledgeDocumentService.validateKnowledgeDocumentExists(documentId);
        AiKnowledgeDO knowledgeDO = knowledgeService.validateKnowledgeExists(documentDO.getKnowledgeId());
        VectorStore vectorStore = getVectorStoreById(knowledgeDO);

        // 2. 文档切片（使用自动检测策略）
        List<Document> documentSegments = splitContentByStrategy(content, documentDO.getSegmentMaxTokens(),
                AiDocumentSplitStrategyEnum.AUTO, documentDO.getUrl());

        // 3.1 存储切片
        List<AiKnowledgeSegmentDO> segmentDOs = convertList(documentSegments, segment -> {
            if (StrUtil.isEmpty(segment.getText())) {
                return null;
            }
            return new AiKnowledgeSegmentDO().setKnowledgeId(documentDO.getKnowledgeId()).setDocumentId(documentId)
                    .setContent(segment.getText()).setContentLength(segment.getText().length())
                    .setVectorId(AiKnowledgeSegmentDO.VECTOR_ID_EMPTY)
                    .setTokens(tokenCountEstimator.estimate(segment.getText()))
                    .setStatus(CommonStatusEnum.ENABLE.getStatus());
        });
        segmentMapper.insertBatch(segmentDOs);
        // 3.2 切片向量化
        for (int i = 0; i < documentSegments.size(); i++) {
            Document segment = documentSegments.get(i);
            AiKnowledgeSegmentDO segmentDO = segmentDOs.get(i);
            writeVectorStore(vectorStore, segmentDO, segment);
        }
        // 4. 阶段二第 3 部分：ES / 原生 Milvus 走 outbox → MQ 增量同步（simple 向量仍同步写，行为不变）
        long nowMs = System.currentTimeMillis();
        segmentDOs.stream().filter(java.util.Objects::nonNull)
                .forEach(segmentDO -> kbSegmentSyncEventPublisher.publishUpsert(
                        segmentDO.getKnowledgeId(), segmentDO.getId(), nowMs));
    }

    @Override
    public void updateKnowledgeSegment(AiKnowledgeSegmentSaveReqVO reqVO) {
        // 1. 校验
        AiKnowledgeSegmentDO oldSegment = validateKnowledgeSegmentExists(reqVO.getId());

        // 2. 删除向量
        VectorStore vectorStore = getVectorStoreById(oldSegment.getKnowledgeId());
        deleteVectorStore(vectorStore, oldSegment);

        // 3.1 更新切片
        AiKnowledgeSegmentDO newSegment = BeanUtils.toBean(reqVO, AiKnowledgeSegmentDO.class);
        segmentMapper.updateById(newSegment);
        // 3.2 重新向量化，必须开启状态
        if (CommonStatusEnum.isEnable(oldSegment.getStatus())) {
            newSegment.setKnowledgeId(oldSegment.getKnowledgeId()).setDocumentId(oldSegment.getDocumentId());
            writeVectorStore(vectorStore, newSegment, new Document(newSegment.getContent()));
        }
        // 4. 阶段二第 3 部分：ES / 原生 Milvus 走 outbox → MQ 增量同步
        kbSegmentSyncEventPublisher.publishUpsert(oldSegment.getKnowledgeId(), reqVO.getId(),
                System.currentTimeMillis());
    }

    @Override
    public void deleteKnowledgeSegment(Long id) {
        // 1. 校验段落存在
        AiKnowledgeSegmentDO segment = validateKnowledgeSegmentExists(id);

        // 2. 删除向量
        VectorStore vectorStore = getVectorStoreById(segment.getKnowledgeId());
        deleteVectorStore(vectorStore, segment);

        // 3. 删除段落记录
        segmentMapper.deleteById(id);
        // 4. 阶段二第 3 部分：双引擎删除走 outbox → MQ 增量同步（消费端以库为准，库中已无此行）
        kbSegmentSyncEventPublisher.publishDelete(segment.getKnowledgeId(), id, System.currentTimeMillis());
    }

    @Override
    public void deleteKnowledgeSegmentByDocumentId(Long documentId) {
        // 1. 查询需要删除的段落
        List<AiKnowledgeSegmentDO> segments = segmentMapper.selectListByDocumentId(documentId);
        if (CollUtil.isEmpty(segments)) {
            return;
        }

        // 2. 批量删除段落记录
        segmentMapper.deleteByIds(convertList(segments, AiKnowledgeSegmentDO::getId));

        // 3. 删除向量存储中的段落
        VectorStore vectorStore = getVectorStoreById(segments.get(0).getKnowledgeId());
        vectorStore.delete(convertList(segments, AiKnowledgeSegmentDO::getVectorId));
        segments.forEach(segment -> elasticsearchIndexService.deleteSegment(segment.getId()));
        // 4. 阶段二第 3 部分：双引擎删除走 outbox → MQ（逐分段一条事件，消费端按库判定已删除）
        long nowMs = System.currentTimeMillis();
        segments.forEach(segment -> kbSegmentSyncEventPublisher.publishDelete(
                segment.getKnowledgeId(), segment.getId(), nowMs));
    }

    @Override
    public void updateKnowledgeSegmentStatus(AiKnowledgeSegmentUpdateStatusReqVO reqVO) {
        // 1. 校验
        AiKnowledgeSegmentDO segment = validateKnowledgeSegmentExists(reqVO.getId());

        // 2. 获取知识库向量实例
        VectorStore vectorStore = getVectorStoreById(segment.getKnowledgeId());

        // 3. 更新状态
        segmentMapper.updateById(new AiKnowledgeSegmentDO().setId(reqVO.getId()).setStatus(reqVO.getStatus()));

        // 4. 更新向量
        if (CommonStatusEnum.isEnable(reqVO.getStatus())) {
            writeVectorStore(vectorStore, segment, new Document(segment.getContent()));
        } else {
            deleteVectorStore(vectorStore, segment);
        }
        // 5. 阶段二第 3 部分：启停也视为内容变更——启用走 upsert、停用按删除处理（消费端以库中 status 为准）
        kbSegmentSyncEventPublisher.publishUpsert(segment.getKnowledgeId(), segment.getId(),
                System.currentTimeMillis());
    }

    @Override
    public void reindexKnowledgeSegmentByKnowledgeId(Long knowledgeId) {
        // 1.1 校验知识库存在
        AiKnowledgeDO knowledge = knowledgeService.validateKnowledgeExists(knowledgeId);
        // 1.2 获取知识库向量实例
        VectorStore vectorStore = getVectorStoreById(knowledge);

        // 2.1 查询知识库下的所有启用状态的段落
        List<AiKnowledgeSegmentDO> segments = segmentMapper.selectListByKnowledgeIdAndStatus(
                knowledgeId, CommonStatusEnum.ENABLE.getStatus());
        if (CollUtil.isEmpty(segments)) {
            return;
        }
        // 2.2 遍历所有段落，先写新向量并切换 vector_id，再删旧向量：
        // 重建期间检索始终有旧向量可用，不会出现“先删后建”的空窗
        for (AiKnowledgeSegmentDO segment : segments) {
            String oldVectorId = segment.getVectorId();
            writeVectorStore(vectorStore, segment, new Document(segment.getContent()));
            if (StrUtil.isNotEmpty(oldVectorId) && !oldVectorId.equals(segment.getVectorId())) {
                vectorStore.delete(List.of(oldVectorId));
            }
        }
        log.info("[reindexKnowledgeSegmentByKnowledgeId][知识库({}) 重新索引完成，共处理 {} 个段落]",
                knowledgeId, segments.size());
    }

    private void writeVectorStore(VectorStore vectorStore, AiKnowledgeSegmentDO segmentDO, Document segment) {
        // 1. 向量存储（元数据补记 embedding 模型名 + 配置版本，便于重建追踪）
        AiKnowledgeDO knowledge = knowledgeService.validateKnowledgeExists(segmentDO.getKnowledgeId());
        AiModelDO embeddingModel = modelService.getModel(knowledge.getEmbeddingModelId());
        String modelName = embeddingModel != null ? embeddingModel.getModel() : knowledge.getEmbeddingModel();
        String modelVersion = embeddingModel != null ? String.valueOf(embeddingModel.getId()) : null;
        // 为什么要 toString 呢？因为部分 VectorStore 实现，不支持 Long 类型，例如说 QdrantVectorStore
        segment.getMetadata().put(VECTOR_STORE_METADATA_KNOWLEDGE_ID, segmentDO.getKnowledgeId().toString());
        segment.getMetadata().put(VECTOR_STORE_METADATA_DOCUMENT_ID, segmentDO.getDocumentId().toString());
        segment.getMetadata().put(VECTOR_STORE_METADATA_SEGMENT_ID, segmentDO.getId().toString());
        segment.getMetadata().put("embeddingModel", modelName);
        segment.getMetadata().put("embeddingVersion", modelVersion);
        vectorStore.add(List.of(segment));

        // 2. 更新向量 ID 与模型/版本快照（先切新 ID 再删旧向量，保证重建期间可检索）
        segmentDO.setVectorId(segment.getId()).setEmbeddingModel(modelName).setEmbeddingVersion(modelVersion);
        segmentMapper.updateById(new AiKnowledgeSegmentDO().setId(segmentDO.getId()).setVectorId(segment.getId())
                .setEmbeddingModel(modelName).setEmbeddingVersion(modelVersion));
        // 阶段一：ES 关键词索引同步（开关 es 时生效；失败进重试队列）
        Long tenantId = cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.getTenantId();
        if (tenantId != null) {
            elasticsearchIndexService.syncSegment(tenantId, segmentDO);
        }
    }

    private void deleteVectorStore(VectorStore vectorStore, AiKnowledgeSegmentDO segmentDO) {
        // 1. 更新向量 ID
        if (StrUtil.isEmpty(segmentDO.getVectorId())) {
            return;
        }
        segmentMapper.updateById(new AiKnowledgeSegmentDO().setId(segmentDO.getId())
                .setVectorId(AiKnowledgeSegmentDO.VECTOR_ID_EMPTY));

        // 2. 删除向量
        vectorStore.delete(List.of(segmentDO.getVectorId()));
        // 3. 删除 ES 关键词索引
        elasticsearchIndexService.deleteSegment(segmentDO.getId());
    }

    @Override
    public AiKnowledgeSegmentRecallRespBO searchKnowledgeSegment(AiKnowledgeSegmentSearchReqBO reqBO) {
        // 1. 校验
        AiKnowledgeDO knowledge = knowledgeService.validateKnowledgeExists(reqBO.getKnowledgeId());
        return doSearch(List.of(knowledge), ObjUtil.defaultIfNull(reqBO.getTopK(), knowledge.getTopK()),
                reqBO.getContent(), reqBO.getMode());
    }

    @Override
    public AiKnowledgeSegmentRecallRespBO searchKnowledgeSegments(List<Long> knowledgeIds, String content) {
        if (CollUtil.isEmpty(knowledgeIds)) {
            return AiKnowledgeSegmentRecallRespBO.empty();
        }
        // ISSUE-107：候选库**服务端按当前用户权限枚举**。
        // 前端/角色配置传来的 id 只作「意愿过滤」：不存在或未授权的 id **静默剔除**并记安全日志，
        // 绝不让越权 id 进入召回（伪造 id 探针在关键词/向量两路都命中不了未授权库）。
        Long tenantId = cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.getTenantId();
        var loginUser = cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUser();
        List<AiKnowledgeDO> authorized = new ArrayList<>();
        for (Long knowledgeId : new java.util.LinkedHashSet<>(knowledgeIds)) {
            if (knowledgeId == null) {
                continue;
            }
            AiKnowledgeDO knowledge;
            try {
                knowledge = knowledgeService.getKnowledge(knowledgeId);
            } catch (Exception ex) {
                knowledge = null;
            }
            if (knowledge == null || !cn.iocoder.yudao.framework.common.enums.CommonStatusEnum.isEnable(
                    knowledge.getStatus())) {
                // 不存在/停用：按越权处理，静默剔除（不向调用方暴露「该库存在与否」）
                securityMetrics.recordDeny(new cn.iocoder.yudao.module.ai.service.knowledge.permission
                                .KnowledgeFilterDeniedException(
                                cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyCode.KB_NOT_FOUND,
                                cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyInternalReason.TRUE_NOT_FOUND,
                                "候选库不存在或停用"),
                        loginUser == null ? null : loginUser.getId(), tenantId, knowledgeId,
                        cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeSecurityMetrics.QueryPhase.READ);
                continue;
            }
            try {
                knowledgePermissionService.authorize(knowledge, loginUser);
                authorized.add(knowledge);
            } catch (cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException ex) {
                // 越权：静默剔除 + 安全日志（审计在异常构造时已记录）
                log.warn("[searchKnowledgeSegments][剔除未授权候选库 {}：{}]", knowledgeId, ex.getDenyCode());
            }
        }
        if (authorized.isEmpty()) {
            return AiKnowledgeSegmentRecallRespBO.empty();
        }
        return doSearch(authorized, null, content, null);
    }

    /**
     * 单库 / 多库共用的检索主流程：重排配置 → 授权 + 双路召回（三态账本）→ 逐库融合/取段落/重排 → 三态裁决。
     *
     * @param requestedTopK 单库入口传入的请求 topK（可为 null）；多库入口传 null，各库用自身配置
     */
    private AiKnowledgeSegmentRecallRespBO doSearch(List<AiKnowledgeDO> knowledges, Integer requestedTopK,
                                                    String content, String mode) {
        // 1. 重排配置（无配置或构建失败则只做双路 + RRF，不阻断检索）
        AiModelDO rerankConfig = null;
        RerankModel rerankModel = null;
        try {
            rerankConfig = modelService.getEnabledRerankModel();
            if (rerankConfig != null) {
                rerankModel = modelService.getRerankModel(rerankConfig);
            }
        } catch (Exception ex) {
            log.warn("[searchKnowledgeSegment][重排模型初始化失败，降级为双路融合] err={}", ex.toString());
        }
        boolean rerankEnabled = rerankModel != null;

        // 2. 双路召回：向量（阈值只作用于该路）+ 关键词（FULLTEXT，编号走精确子串）
        // mode 为验收诊断参数：vector 仅向量、keyword 仅关键词、空/fused 双路；权限/版本排除在此短路
        String searchMode = StrUtil.blankToDefault(mode, "fused");
        List<RecallTarget> targets = new ArrayList<>(knowledges.size());
        for (AiKnowledgeDO knowledge : knowledges) {
            int topK = resolveTopK(requestedTopK, knowledge);
            int candidateK = rerankEnabled ? topK * RERANK_RETRIEVAL_FACTOR : topK;
            targets.add(new RecallTarget(knowledge, candidateK));
        }
        DualRouteRecall recall = recallOrchestrator.recall(targets, content, searchMode);

        // 3. 逐库：融合 → 取段落 → 重排 → 截断到各库 topK
        List<AiKnowledgeSegmentSearchRespBO> result = new ArrayList<>();
        for (RecallTarget target : targets) {
            KnowledgeRoutes routes = recall.routes().get(target.knowledge().getId());
            if (routes == null) {
                continue; // 权限/版本排除项
            }
            int topK = resolveTopK(requestedTopK, target.knowledge());
            result.addAll(finishSearch(target.knowledge(), content, topK, target.topK(), routes, searchMode,
                    rerankEnabled, rerankConfig, rerankModel));
        }

        // 4. 三态裁决：全候选 infra 失败、或部分失败且无任何结果 → 稳定错误码；否则带 incomplete 返回
        securityMetrics.recordOutcome(recall.outcome(), !result.isEmpty());
        recall.outcome().assertServicable(!result.isEmpty());
        AiKnowledgeSegmentRecallRespBO respBO = new AiKnowledgeSegmentRecallRespBO();
        respBO.setSegments(result);
        respBO.setIncomplete(recall.outcome().isIncomplete());
        return respBO;
    }

    private static int resolveTopK(Integer requestedTopK, AiKnowledgeDO knowledge) {
        Integer topK = ObjUtil.defaultIfNull(requestedTopK, knowledge.getTopK());
        return topK == null || topK <= 0 ? 10 : topK;
    }

    private List<AiKnowledgeSegmentSearchRespBO> finishSearch(AiKnowledgeDO knowledge, String content, int topK,
                                                               int candidateK, KnowledgeRoutes routes, String mode,
                                                               boolean rerankEnabled, AiModelDO rerankConfig,
                                                               RerankModel rerankModel) {
        List<RetrievalHit> vectorHits = routes.vector() == null ? ListUtil.empty() : routes.vector().hits();
        List<RetrievalHit> keywordHits = routes.keyword() == null ? ListUtil.empty() : routes.keyword().hits();
        log.info("[searchKnowledgeSegment][知识库({}) 双路召回] mode={} vector={} keyword={}",
                knowledge.getId(), mode, vectorHits.size(), keywordHits.size());
        if (CollUtil.isEmpty(vectorHits) && CollUtil.isEmpty(keywordHits)) {
            return ListUtil.empty();
        }
        List<RetrievalHit> fusedHits = rrfFusionService.fuse(vectorHits, keywordHits, candidateK);

        // 按融合顺序取段落
        List<Long> segmentIds = convertList(fusedHits, RetrievalHit::segmentId);
        Map<Long, AiKnowledgeSegmentDO> segmentMap = convertMap(
                segmentMapper.selectByIds(segmentIds), AiKnowledgeSegmentDO::getId);
        List<Document> candidates = new ArrayList<>();
        for (RetrievalHit hit : fusedHits) {
            AiKnowledgeSegmentDO segment = segmentMap.get(hit.segmentId());
            if (segment == null) {
                continue;
            }
            candidates.add(Document.builder().id(String.valueOf(segment.getId())).text(segment.getContent())
                    .metadata(Map.of(VECTOR_STORE_METADATA_KNOWLEDGE_ID, String.valueOf(knowledge.getId()),
                            VECTOR_STORE_METADATA_SEGMENT_ID, String.valueOf(segment.getId())))
                    .score(hit.score()).build());
        }
        if (candidates.isEmpty()) {
            return ListUtil.empty();
        }

        // 融合后接现有 rerank；失败保持融合顺序（L194 口径：阈值不回套重排分）
        if (rerankEnabled) {
            try {
                RerankResponse rerankResponse = rerankModel.call(new RerankRequest(content, candidates,
                        DashScopeRerankOptions.builder().withTopN(topK).withModel(rerankConfig.getModel()).build()));
                List<Document> reranked = convertList(rerankResponse.getResults(), documentWithScore -> {
                    if (documentWithScore.getScore() == null) {
                        return null;
                    }
                    Document output = documentWithScore.getOutput();
                    return Document.builder().id(output.getId()).text(output.getText())
                            .metadata(output.getMetadata()).score(documentWithScore.getScore()).build();
                });
                if (CollUtil.isNotEmpty(reranked)) {
                    candidates = reranked;
                }
            } catch (Exception ex) {
                log.warn("[searchKnowledgeSegment][知识库({})重排失败，返回融合候选原序] err={}",
                        knowledge.getId(), ex.toString());
            }
        }

        // 构建结果（按候选顺序，取 topK）
        List<AiKnowledgeSegmentSearchRespBO> result = new ArrayList<>();
        for (Document document : candidates) {
            if (result.size() >= topK) {
                break;
            }
            Long segmentId = parseSegmentId(document.getId());
            AiKnowledgeSegmentDO segment = segmentId != null ? segmentMap.get(segmentId) : null;
            if (segment == null) {
                continue;
            }
            result.add(BeanUtils.toBean(segment, AiKnowledgeSegmentSearchRespBO.class)
                    .setScore(document.getScore() != null ? document.getScore() : 0D));
        }
        // 增加召回次数（仅对实际返回的段落）
        if (CollUtil.isNotEmpty(result)) {
            segmentMapper.updateRetrievalCountIncrByIds(convertList(result, AiKnowledgeSegmentSearchRespBO::getId));
        }
        return result;
    }

    private static Long parseSegmentId(String id) {
        try {
            return id != null ? Long.valueOf(id) : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    @Override
    public List<AiKnowledgeSegmentDO> splitContent(String url, Integer segmentMaxTokens) {
        // 1. 读取 URL 内容
        String content = knowledgeDocumentService.readUrl(url);

        // 2.1 自动检测文档类型并选择策略
        AiDocumentSplitStrategyEnum strategy = detectDocumentStrategy(content, url);
        // 2.2 文档切片
        List<Document> documentSegments = splitContentByStrategy(content, segmentMaxTokens, strategy, url);

        // 3. 转换为段落对象
        return convertList(documentSegments, segment -> {
            if (StrUtil.isEmpty(segment.getText())) {
                return null;
            }
            return new AiKnowledgeSegmentDO()
                    .setContent(segment.getText())
                    .setContentLength(segment.getText().length())
                    .setTokens(tokenCountEstimator.estimate(segment.getText()));
        });
    }

    /**
     * 校验段落是否存在
     *
     * @param id 文档编号
     * @return 段落信息
     */
    private AiKnowledgeSegmentDO validateKnowledgeSegmentExists(Long id) {
        AiKnowledgeSegmentDO knowledgeSegment = segmentMapper.selectById(id);
        if (knowledgeSegment == null) {
            throw exception(KNOWLEDGE_SEGMENT_NOT_EXISTS);
        }
        return knowledgeSegment;
    }

    private VectorStore getVectorStoreById(AiKnowledgeDO knowledge) {
        return modelService.getOrCreateVectorStore(knowledge.getEmbeddingModelId(), VECTOR_STORE_METADATA_TYPES);
    }

    private VectorStore getVectorStoreById(Long knowledgeId) {
        AiKnowledgeDO knowledge = knowledgeService.validateKnowledgeExists(knowledgeId);
        return getVectorStoreById(knowledge);
    }

    /**
     * 根据策略切分内容
     *
     * @param content 文档内容
     * @param segmentMaxTokens 分段的最大 Token 数
     * @param strategy 切片策略
     * @param url 文档 URL（用于自动检测文件类型）
     * @return 切片后的文档列表
     */
    @SuppressWarnings("EnhancedSwitchMigration")
    private List<Document> splitContentByStrategy(String content, Integer segmentMaxTokens,
                                                  AiDocumentSplitStrategyEnum strategy, String url) {
        // 自动检测策略
        if (strategy == AiDocumentSplitStrategyEnum.AUTO) {
            strategy = detectDocumentStrategy(content, url);
            log.info("[splitContentByStrategy][自动检测到文档策略: {}]", strategy.getName());
        }
        // 根据策略切分
        TextSplitter textSplitter;
        switch (strategy) {
            case MARKDOWN_QA:
                textSplitter = new MarkdownQaSplitter(segmentMaxTokens);
                break;
            case SEMANTIC:
                textSplitter = new SemanticTextSplitter(segmentMaxTokens);
                break;
            case PARAGRAPH:
                textSplitter = new SemanticTextSplitter(segmentMaxTokens, 0); // 段落切分，无重叠
                break;
            case TOKEN:
            default:
                textSplitter = buildTokenTextSplitter(segmentMaxTokens);
                break;
        }
        // 执行切分
        return textSplitter.apply(Collections.singletonList(new Document(content)));
    }

    /**
     * 自动检测文档类型并选择切片策略
     *
     * @param content 文档内容
     * @param url 文档 URL
     * @return 推荐的切片策略
     */
    private AiDocumentSplitStrategyEnum detectDocumentStrategy(String content, String url) {
        if (StrUtil.isEmpty(content)) {
            return AiDocumentSplitStrategyEnum.TOKEN;
        }
        // 1. 检测 Markdown QA 格式
        if (isMarkdownQaFormat(content, url)) {
            return AiDocumentSplitStrategyEnum.MARKDOWN_QA;
        }
        // 2. 检测普通 Markdown 文档
        if (isMarkdownDocument(url)) {
            return AiDocumentSplitStrategyEnum.SEMANTIC;
        }
        // 3. 默认使用语义切分（比 Token 切分更智能）
        return AiDocumentSplitStrategyEnum.SEMANTIC;
    }

    /**
     * 检测是否为 Markdown QA 格式
     * 特征：包含多个二级标题（## ）且标题后紧跟答案内容
     */
    private boolean isMarkdownQaFormat(String content, String url) {
        // 文件扩展名判断
        if (StrUtil.isNotEmpty(url) && !url.toLowerCase().endsWith(".md")) {
            return false;
        }

        // 统计二级标题数量
        long h2Count = content.lines()
                .filter(line -> line.trim().startsWith("## "))
                .count();

        // 要求一：至少包含 2 个二级标题才认为是 QA 格式
        if (h2Count < 2) {
            return false;
        }

        // 要求二：检查标题占比（QA 文档标题行数相对较多），如果二级标题占比超过 10%，认为是 QA 格式
        long totalLines = content.lines().count();
        double h2Ratio = (double) h2Count / totalLines;
        return h2Ratio > 0.1;
    }

    /**
     * 检测是否为 Markdown 文档
     */
    private boolean isMarkdownDocument(String url) {
        return StrUtil.endWithAnyIgnoreCase(url, ".md", ".markdown");
    }

    /**
     * 构建基于 Token 的文本切片器（原有逻辑保留）
     */
    private static TextSplitter buildTokenTextSplitter(Integer segmentMaxTokens) {
        return TokenTextSplitter.builder()
                .withChunkSize(segmentMaxTokens)
                .withMinChunkSizeChars(Integer.MAX_VALUE) // 忽略字符的截断
                .withMinChunkLengthToEmbed(1) // 允许的最小有效分段长度
                .withMaxNumChunks(Integer.MAX_VALUE)
                .withKeepSeparator(true) // 保留分隔符
                .build();
    }

    @Override
    public List<AiKnowledgeSegmentProcessRespVO> getKnowledgeSegmentProcessList(List<Long> documentIds) {
        if (CollUtil.isEmpty(documentIds)) {
            return Collections.emptyList();
        }
        return segmentMapper.selectProcessList(documentIds);
    }

    @Override
    public Long createKnowledgeSegment(AiKnowledgeSegmentSaveReqVO createReqVO) {
        // 1.1 校验文档是否存在
        AiKnowledgeDocumentDO document = knowledgeDocumentService
                .validateKnowledgeDocumentExists(createReqVO.getDocumentId());
        // 1.2 获取知识库信息
        AiKnowledgeDO knowledge = knowledgeService.validateKnowledgeExists(document.getKnowledgeId());
        // 1.3 校验 token 熟练
        Integer tokens = tokenCountEstimator.estimate(createReqVO.getContent());
        if (tokens > document.getSegmentMaxTokens()) {
            throw exception(KNOWLEDGE_SEGMENT_CONTENT_TOO_LONG, tokens, document.getSegmentMaxTokens());
        }

        // 2. 保存段落
        AiKnowledgeSegmentDO segment = BeanUtils.toBean(createReqVO, AiKnowledgeSegmentDO.class)
                .setKnowledgeId(knowledge.getId()).setDocumentId(document.getId())
                .setContentLength(createReqVO.getContent().length()).setTokens(tokens)
                .setVectorId(AiKnowledgeSegmentDO.VECTOR_ID_EMPTY)
                .setRetrievalCount(0).setStatus(CommonStatusEnum.ENABLE.getStatus());
        segmentMapper.insert(segment);

        // 3. 向量化
        writeVectorStore(getVectorStoreById(knowledge), segment, new Document(segment.getContent()));
        // 4. 阶段二第 3 部分：ES / 原生 Milvus 走 outbox → MQ 增量同步
        kbSegmentSyncEventPublisher.publishUpsert(knowledge.getId(), segment.getId(),
                System.currentTimeMillis());
        return segment.getId();
    }

    @Override
    public AiKnowledgeSegmentDO getKnowledgeSegment(Long id) {
        return segmentMapper.selectById(id);
    }

    @Override
    public List<AiKnowledgeSegmentDO> getKnowledgeSegmentList(Collection<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            return Collections.emptyList();
        }
        return segmentMapper.selectByIds(ids);
    }

}
