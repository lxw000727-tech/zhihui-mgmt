package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import java.util.stream.Collectors;

/** 结构化条件 → Milvus expr；只做翻译。 */
public class MilvusFilterTranslator {
    public static String toExpr(KnowledgeFilter f) {
        StringBuilder sb = new StringBuilder();
        sb.append("tenant == ").append(f.getTenantId())
          .append(" and knowledge == ").append(f.getKnowledgeId())
          .append(" and perm == ").append(f.getPermissionVersion());
        if (!f.isDeptAll()) {
            String depts = f.getDeptIds().stream().map(String::valueOf).collect(Collectors.joining(", "));
            sb.append(" and (");
            boolean first = true;
            for (Long d : f.getDeptIds()) {
                if (!first) sb.append(" or ");
                sb.append("ARRAY_CONTAINS(dept_ids, ").append(d).append(")");
                first = false;
            }
            sb.append(")");
        }
        return sb.toString();
    }
}
