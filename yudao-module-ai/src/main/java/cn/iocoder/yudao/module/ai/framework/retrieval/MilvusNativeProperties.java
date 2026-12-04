package cn.iocoder.yudao.module.ai.framework.retrieval;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 原生 Milvus 检索配置（任务 4）。
 *
 * <p>读只走别名；集合与别名的物理名都带 `tuopu_` 前缀，避免误碰共享环境已有集合。
 */
@Slf4j
@Data
@Component
@ConfigurationProperties(prefix = "yudao.ai.retrieval.milvus")
public class MilvusNativeProperties {

    private String host = "192.168.150.101";
    private int port = 19530;
    /** 物理集合名（由重建/同步流程写入） */
    private String collection = "tuopu_kb_seg_native_v1";
    /** 读别名（检索只认这个） */
    private String alias = "tuopu_kb_seg_read_milvus";
    /** 向量维度：与 text-embedding-v3 一致 */
    private int dimension = 1024;
    /** 索引类型：FLAT（精确）| HNSW */
    private String indexType = "FLAT";
    /** 度量：COSINE */
    private String metricType = "COSINE";
    /** 检索一致性级别：Strong（验收/探针）| Bounded | Eventually */
    private String consistencyLevel = "Strong";
    /** 建集合超时（秒） */
    private long loadTimeoutSeconds = 60L;

    public void validate() {
        if (collection == null || !collection.startsWith("tuopu_")) {
            throw new IllegalStateException("Milvus collection 必须以 tuopu_ 前缀：" + collection);
        }
        if (alias == null || !alias.startsWith("tuopu_")) {
            throw new IllegalStateException("Milvus alias 必须以 tuopu_ 前缀：" + alias);
        }
        if (dimension <= 0) {
            dimension = 1024;
        }
        log.info("[MilvusNativeProperties] host={}:{} collection={} alias={} dim={} index={} metric={} consistency={}",
                host, port, collection, alias, dimension, indexType, metricType, consistencyLevel);
    }
}