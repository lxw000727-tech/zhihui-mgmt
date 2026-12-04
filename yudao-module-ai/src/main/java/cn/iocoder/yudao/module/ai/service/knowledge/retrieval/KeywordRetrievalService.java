package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 关键词路：MySQL ngram FULLTEXT（ai_knowledge_segment.ft_content）。
 *
 * 全部参数绑定；tenant_id / knowledge_id / deleted / status 显式过滤。
 * 结构化编号（订单号、合同号等）额外走 LOCATE 精确子串查询，不依赖全文分词——
 * ngram 对长编号常被切成无意义片段，编号类问题必须保留精确匹配通道。
 */
@Slf4j
@Service
public class KeywordRetrievalService implements RetrievalService {

    private static final Pattern STRUCTURED_CODE = Pattern.compile("[A-Za-z]{2,}[A-Za-z0-9_-]*\\d{3,}");

    @Resource
    private JdbcTemplate jdbcTemplate;
    @Resource
    private ElasticsearchIndexService elasticsearchIndexService;
    @Resource
    private cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalEngineProperties retrievalEngineProperties;
    @Resource
    private cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService knowledgePermissionService;

    @Override
    public List<RetrievalHit> retrieve(AiKnowledgeDO knowledge, String query, int topK) {
        try {
            return doRetrieve(knowledge, query, topK);
        } catch (Exception ex) {
            if (RetrievalExceptionClassifier.isInfrastructure(ex)) {
                log.error("[retrieve][KEYWORD][单库基础设施失败，已隔离] tenant={} knowledge={} err={}",
                        TenantContextHolder.getTenantId(), knowledge != null ? knowledge.getId() : null, ex.toString());
                RetrievalDegradationContext.markIncomplete();
                return java.util.List.of();
            }
            throw ex;
        }
    }

    private List<RetrievalHit> doRetrieve(AiKnowledgeDO knowledge, String query, int topK) {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        cn.iocoder.yudao.framework.security.core.LoginUser loginUser =
                cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUser();
        if (loginUser == null) {
            return java.util.List.of();
        }
        try {
            knowledgePermissionService.checkAndBuild(knowledge, loginUser);
        } catch (cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException
                 | cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterVersionException ex) {
            log.warn("[retrieve][KEYWORD][库不可见] tenant={} user={} knowledge={} reason={}",
                    tenantId, loginUser.getId(), knowledge.getId(), ex.getMessage());
            return java.util.List.of();
        }
        if ("es".equalsIgnoreCase(retrievalEngineProperties.getKeywordBackend())
                && elasticsearchIndexService.isAvailable()) {
            List<Long> ids = elasticsearchIndexService.search(query, tenantId, knowledge.getId(), topK);
            List<RetrievalHit> hits = new ArrayList<>(ids.size());
            int esRank = 1;
            for (Long id : ids) {
                hits.add(new RetrievalHit(id, 0D, esRank++, "KEYWORD_ES"));
            }
            return hits;
        }
        Map<Long, RetrievalHit> merged = new LinkedHashMap<>();
        int rank = 1;
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, MATCH(content) AGAINST (? IN NATURAL LANGUAGE MODE) AS score " +
                        "FROM ai_knowledge_segment " +
                        "WHERE tenant_id = ? AND knowledge_id = ? AND deleted = 0 AND status = 0 " +
                        "AND MATCH(content) AGAINST (? IN NATURAL LANGUAGE MODE) " +
                        "ORDER BY score DESC, id ASC LIMIT ?",
                query, tenantId, knowledge.getId(), query, topK);
        for (Map<String, Object> row : rows) {
            Long id = ((Number) row.get("id")).longValue();
            double score = row.get("score") instanceof Number number ? number.doubleValue() : 0D;
            merged.put(id, new RetrievalHit(id, score, rank++, route()));
        }

        // 结构化编号：走精确子串通道，避免 ngram 把编号切碎；结果只补位，不覆盖全文排名
        String code = extractStructuredCode(query);
        if (code != null) {
            int remaining = Math.max(0, topK - merged.size());
            if (remaining > 0) {
                List<Map<String, Object>> exactRows = jdbcTemplate.queryForList(
                        "SELECT id FROM ai_knowledge_segment " +
                                "WHERE tenant_id = ? AND knowledge_id = ? AND deleted = 0 AND status = 0 " +
                                "AND LOCATE(?, content) > 0 ORDER BY id ASC LIMIT ?",
                        tenantId, knowledge.getId(), code, remaining);
                for (Map<String, Object> row : exactRows) {
                    Long id = ((Number) row.get("id")).longValue();
                    merged.putIfAbsent(id, new RetrievalHit(id, 0D, rank++, route()));
                }
            }
        }
        return new ArrayList<>(merged.values());
    }

    /**
     * 从问题中提取结构化编号（字母开头 + 数字，如 XSDD20261201000001 / CGDD-2026-001）。
     */
    static String extractStructuredCode(String query) {
        if (query == null) {
            return null;
        }
        java.util.regex.Matcher matcher = STRUCTURED_CODE.matcher(query);
        return matcher.find() ? matcher.group() : null;
    }

    @Override
    public String route() {
        return "KEYWORD";
    }
}