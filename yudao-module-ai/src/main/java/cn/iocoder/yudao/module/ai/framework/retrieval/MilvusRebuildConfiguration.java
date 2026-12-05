package cn.iocoder.yudao.module.ai.framework.retrieval;

import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.MilvusRebuildService;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.NativeMilvusRetrievalService;
import io.milvus.client.MilvusServiceClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 重建服务装配：复用原生 Milvus 客户端，flush 采用 ISSUE-106 纪律（10s 起、×2、上限 60s、5 次、总 5 分钟）。
 */
@Configuration
public class MilvusRebuildConfiguration {

    /** 增量同步服务：复用原生客户端 + 生产读别名（写与读同一别名指向的集合） */
    @Bean
    public cn.iocoder.yudao.module.ai.service.knowledge.retrieval.MilvusSyncService milvusSyncService(
            MilvusNativeProperties properties, NativeMilvusRetrievalService nativeService,
            org.springframework.jdbc.core.JdbcTemplate jdbcTemplate) {
        return new cn.iocoder.yudao.module.ai.service.knowledge.retrieval.MilvusSyncService(
                jdbcTemplate, nativeService.client(), properties.getAlias());
    }

    @Bean
    public MilvusRebuildService milvusRebuildService(MilvusNativeProperties properties,
                                                     NativeMilvusRetrievalService nativeService) {
        MilvusServiceClient client = nativeService.client();
        if (client == null) {
            throw new IllegalStateException("原生 Milvus 客户端未初始化，无法装配重建服务");
        }
        return MilvusRebuildService.withIssue106Discipline(properties, client);
    }

    /**
     * 串行域守卫（阶段二第 3 部分）：增量同步持全局读锁，全量重建持全局写锁。
     * 用 Redisson 而非 JVM 锁，多实例部署时同样互斥。
     */
    @Bean
    public cn.iocoder.yudao.module.ai.service.knowledge.retrieval.SerialGuard serialGuard(
            org.redisson.api.RedissonClient redissonClient) {
        return new cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RedissonSerialGuard(redissonClient);
    }
}