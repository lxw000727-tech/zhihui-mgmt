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
    private String esIndex = "tuopu_knowledge_segment";
    private String milvusCollection = "tuopu_knowledge_segment";
}