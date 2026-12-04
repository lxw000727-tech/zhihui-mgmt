package cn.iocoder.yudao.module.ai.framework.retrieval;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 线程池生命周期：容器停止时 {@code shutdownNow} 中断在飞任务并等待终止，保证不泄漏线程。
 *
 * <p>不依赖 Bean 的 destroyMethod 字符串反射，显式实现 {@link SmartLifecycle}，
 * 停止阶段晚于请求处理、早于基础设施销毁。
 */
@Slf4j
@Component
public class KnowledgeRetrievalExecutorLifecycle implements SmartLifecycle {

    private final ThreadPoolExecutor executor;
    private volatile boolean running;

    public KnowledgeRetrievalExecutorLifecycle(
            @Qualifier(KnowledgeRetrievalExecutorConfiguration.EXECUTOR_BEAN_NAME) ThreadPoolExecutor executor) {
        this.executor = executor;
    }

    @Override
    public void start() {
        running = true;
    }

    @Override
    public void stop() {
        running = false;
        executor.shutdownNow();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                log.error("[knowledgeRetrievalExecutor] 5s 内未终止，activeCount={}", executor.getActiveCount());
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE - 100;
    }
}