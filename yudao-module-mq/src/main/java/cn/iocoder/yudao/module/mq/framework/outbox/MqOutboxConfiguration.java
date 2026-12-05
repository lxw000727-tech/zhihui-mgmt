package cn.iocoder.yudao.module.mq.framework.outbox;

import cn.iocoder.yudao.framework.mq.core.MqConstants;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 发件箱装配。
 *
 * <p>只声明两类基础设施：交换机（业务队列由各自模块绑定）与投递线程池。
 * 关闭方式：{@code yudao.mq.outbox.enabled=false}——此时既不投递也不装配交换机，
 * outbox 行照常落库，恢复开关后补投。
 *
 * @author 拓普 ERP
 */
@Slf4j
@Configuration
@EnableScheduling // 投递器是定时任务；此处重复声明无副作用（项目内已有多处开启）
// 开启 @RabbitListener 处理：没有它监听容器不会启动，队列也不会被 RabbitAdmin 声明
// （RabbitTemplate 是懒连接，只有监听容器才会在启动时建连并声明队列/绑定）
@EnableRabbit
@EnableConfigurationProperties(MqOutboxProperties.class)
@ConditionalOnProperty(prefix = "yudao.mq.outbox", name = "enabled", matchIfMissing = true)
public class MqOutboxConfiguration {

    @jakarta.annotation.Resource
    private MqOutboxProperties properties;

    @PostConstruct
    public void clamp() {
        properties.validateAndClamp();
        log.info("[MqOutboxConfiguration] outbox 已启用：batchSize={} maxRetry={} backoff={}s immediate={} scan={}ms",
                properties.getBatchSize(), properties.getMaxRetry(), properties.getBackoffSeconds(),
                properties.isImmediateDispatch(), properties.getScanIntervalMs());
    }

    /**
     * 业务事件主交换机（持久化、不自动删除）
     */
    @Bean
    public TopicExchange tuopuMqTopicExchange() {
        return new TopicExchange(MqConstants.EXCHANGE_TOPIC, true, false);
    }

    /**
     * 死信交换机：消费端 nack(requeue=false) 的消息落这里，便于排查与人工补偿
     */
    @Bean
    public DirectExchange tuopuMqDlxExchange() {
        return new DirectExchange(MqConstants.EXCHANGE_DLX, true, false);
    }

    /**
     * 投递线程池：daemon + 有界队列 + CallerRuns（队列满时退化为调用线程投递，不丢任务）
     */
    @Bean(name = "mqOutboxDispatchExecutor")
    public Executor mqOutboxDispatchExecutor() {
        org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor executor =
                new org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor();
        int threads = properties.getDispatchThreads();
        executor.setCorePoolSize(threads);
        executor.setMaxPoolSize(threads);
        executor.setQueueCapacity(1000);
        executor.setThreadNamePrefix("mq-outbox-");
        executor.setDaemon(true);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(5);
        executor.initialize();
        return executor;
    }

}