package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import java.util.stream.Collectors;

/** 结构化条件 → ES bool filter JSON；只做翻译，不手拼业务语义。 */
public class EsFilterTranslator {
    public static String toJson(KnowledgeFilter f) {
        StringBuilder sb = new StringBuilder("{\"bool\":{\"filter\":[");
        sb.append("{\"term\":{\"tenant_id\":").append(f.getTenantId()).append("}},");
        sb.append("{\"term\":{\"knowledge_id\":").append(f.getKnowledgeId()).append("}},");
        sb.append("{\"term\":{\"permission_version\":").append(f.getPermissionVersion()).append("}}");
        if (f.isDeptAll()) {
            // ALL 语义显式表达为 dept_all=true，不再写入或依赖 "ALL" 字符串占位
            sb.append(",{\"term\":{\"dept_all\":true}}");
        } else {
            String depts = f.getDeptIds().stream().map(String::valueOf).collect(Collectors.joining(","));
            sb.append(",{\"terms\":{\"dept_ids\":[").append(depts).append("]}}");
        }
        return sb.append("]}}").toString();
    }
}
