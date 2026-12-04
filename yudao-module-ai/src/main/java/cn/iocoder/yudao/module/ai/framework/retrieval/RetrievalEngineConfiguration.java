package cn.iocoder.yudao.module.ai.framework.retrieval;

import org.springframework.ai.vectorstore.milvus.autoconfigure.MilvusServiceClientProperties;
import org.springframework.ai.vectorstore.milvus.autoconfigure.MilvusVectorStoreProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 检索引擎接入配置：
 * - 注册 Milvus 客户端/集合属性（local profile 排除了 Milvus 自动配置，需要手动注册属性 Bean）
 * - 开启 Spring 定时任务（ES 失败重试队列刷盘）
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties({MilvusVectorStoreProperties.class, MilvusServiceClientProperties.class})
public class RetrievalEngineConfiguration {
}