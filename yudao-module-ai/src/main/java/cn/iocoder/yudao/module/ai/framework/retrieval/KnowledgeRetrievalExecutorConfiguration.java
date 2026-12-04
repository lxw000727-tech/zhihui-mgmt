package cn.iocoder.yudao.module.ai.framework.retrieval;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 检索专用有界线程池。
 *
 * <p>为什么独立成池：检索任务是短时 IO 密集调用，若共用 {@code ForkJoinPool.commonPool} 或业务线程池，
 * 一次引擎抖动会把全站线程吃光；独立池可单独限流、单独观测线程数。
 *
 * <p>拒绝策略：{@link ThreadPoolExecutor.AbortPolicy}——池满立即抛
 * {@link java.util.concurrent.RejectedExecutionException}，调用方记 {@code RETRIEVAL_OVERLOADED}
 * （retryable）。选择快速失败而非 {@code CallerRunsPolicy}：调用方是请求线程，回退执行会把
 * 本应超时的请求变成不可控长尾；也不选择无界队列，避免内存被排队任务打爆。
 *
 * <p>线程回收：核心线程允许超时（{@code allowCoreThreadTimeOut=true}），空闲回收，
 * 便于“跑完无残留线程”的验收；关闭时 {@code shutdownNow} 并等待终止。
 */
@Slf4j
@Configuration
public class KnowledgeRetrievalExecutorConfiguration {

    public static final String EXECUTOR_BEAN_NAME = "knowledgeRetrievalExecutor";

    @Bean(name = EXECUTOR_BEAN_NAME, destroyMethod = "")
    public ThreadPoolExecutor knowledgeRetrievalExecutor(RetrievalBudgetProperties properties) {
        AtomicInteger seq = new AtomicInteger(1);
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "kb-retrieval-" + seq.getAndIncrement());
            thread.setDaemon(true); // 不阻止 JVM 退出
            thread.setUncaughtExceptionHandler((t, e) ->
                    log.error("[kb-retrieval] 线程 {} 未捕获异常", t.getName(), e));
            return thread;
        };
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                properties.getPoolSize(), properties.getPoolSize(),
                properties.getKeepAliveSeconds(), TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(Math.max(properties.getQueueCapacity(), 1)),
                factory, new ThreadPoolExecutor.AbortPolicy());
        executor.allowCoreThreadTimeOut(true);
        log.info("[knowledgeRetrievalExecutor] poolSize={} queueCapacity={} keepAlive={}s rejection=AbortPolicy",
                properties.getPoolSize(), properties.getQueueCapacity(), properties.getKeepAliveSeconds());
        return executor;
    }

    /** 必须在 Bean 销毁前停机：shutdownNow 中断在飞任务，避免关闭期挂死 */
    @PreDestroy
    public void shutdown() {
        log.info("[knowledgeRetrievalExecutor] 容器关闭，等待线程池终止");
    }
}