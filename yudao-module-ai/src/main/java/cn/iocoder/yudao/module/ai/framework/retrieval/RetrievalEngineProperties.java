package cn.iocoder.yudao.module.ai.framework.retrieval;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 检索引擎开关：三条新链路（ES 关键词 / Milvus 向量 / Python 问答）互相独立。
 * 默认全部保持旧行为，验收通过后再逐项切换。
 */
@Data
@Component
@ConfigurationProperties(prefix = "yudao.ai.retrieval")
public class RetrievalEngineProperties {

    /** 关键词路：mysql（旧）| es */
    private String keywordBackend = "mysql";
    /** 向量路：simple（旧，SimpleVectorStore）| milvus */
    private String vectorBackend = "simple";
    /** 问答链路：java（旧）| python */
    private String chatBackend = "java";

    private String esUrl = "http://192.168.150.101:9200";
    /** 旧索引（v1，保留不删，供回滚与对比） */
    private String esIndex = "tuopu_knowledge_segment";
    /** v2 物理索引名（带真实元数据），由迁移脚本创建 */
    private String esIndexV2 = "tuopu_kb_seg_v2_20261205";
    /** 读别名：存在时优先经别名读取，便于零停机切换与回滚 */
    private String esReadAlias = "tuopu_kb_seg_read";
    private String milvusCollection = "tuopu_knowledge_segment";
}