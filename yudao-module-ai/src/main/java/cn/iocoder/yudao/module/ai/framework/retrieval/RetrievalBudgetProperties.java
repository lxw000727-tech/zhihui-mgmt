package cn.iocoder.yudao.module.ai.framework.retrieval;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 检索预算与执行资源（双层超时的数值来源）。
 *
 * <h2>两层超时</h2>
 * <ul>
 *   <li><b>内层（引擎客户端）</b>：{@code innerConnectTimeoutMs} / {@code innerReadTimeoutMs}——
 *       连接与读取超时，作用在 HTTP 客户端（ES / DashScope embedding）与 gRPC deadline（Milvus）。</li>
 *   <li><b>外层（检索层 Future 预算）</b>：每路 {@code min(perKnowledgeMs, 剩余总 deadline)}，
 *       总 deadline 为 {@code totalMs}；单调时钟（{@code System.nanoTime()}）。</li>
 * </ul>
 * 内层必须 &lt; 外层，否则外层先到、内层永远用不上，取消只能靠中断（对阻塞 IO 不可靠）。
 *
 * <h2>数值依据</h2>
 * <ul>
 *   <li>perKnowledgeMs=1500：单库双路召回 p95 约 400–700ms（阶段一实测），留 2 倍余量；</li>
 *   <li>totalMs=4000：chat 端最多 4 个绑定库，串行最坏 4×1500=6000ms，4s 总预算保证最坏 2 库超时后
 *       剩余库不再启动（有结果即可 incomplete 返回）；</li>
 *   <li>innerReadTimeoutMs=2000 &gt; perKnowledgeMs=1500 会失效，因此内层读超时取 1200，恒小于单库预算；</li>
 *   <li>poolSize=8：单请求最多 4 库 × 2 路 = 8 个任务，单请求可一次性全部提交；并发请求共用池，
 *       队列 64 兜住突发，拒绝策略 AbortPolicy（宁可快速失败并计 OVERLOADED，也不无界排队拖死线程）。</li>
 * </ul>
 *
 * <h2>非法值处理：钳制（clamp）</h2>
 * 非法值（≤0、内层≥外层、队列&lt;0）不阻断启动，钳到相邻合法值并 WARN；理由是运维误配不应让
 * 整个 AI 模块起不来，而钳制后的行为可预测且有日志留痕。钳制结果在启动日志中打印一次。
 */
@Slf4j
@Data
@Component
@ConfigurationProperties(prefix = "yudao.ai.retrieval.budget")
public class RetrievalBudgetProperties {

    /** 单库（单路）预算，毫秒 */
    private long perKnowledgeMs = 1500L;
    /** 请求总 deadline，毫秒 */
    private long totalMs = 4000L;
    /** 内层连接超时，毫秒 */
    private long innerConnectTimeoutMs = 500L;
    /** 内层读取超时，毫秒（必须 < perKnowledgeMs） */
    private long innerReadTimeoutMs = 1200L;
    /** 检索线程池容量（并发任务数） */
    private int poolSize = 8;
    /** 等待队列容量；0 表示不排队（直接拒绝） */
    private int queueCapacity = 64;
    /** 空闲线程存活秒数：允许核心线程超时回收，避免长期占用 */
    private long keepAliveSeconds = 60L;

    @PostConstruct
    public void validateAndClamp() {
        long originalPerKnowledge = perKnowledgeMs;
        long originalTotal = totalMs;
        long originalInnerRead = innerReadTimeoutMs;
        int originalPool = poolSize;
        int originalQueue = queueCapacity;
        long originalKeepAlive = keepAliveSeconds;

        if (perKnowledgeMs <= 0) {
            perKnowledgeMs = 1500L;
        }
        if (totalMs <= 0) {
            totalMs = 4000L;
        }
        if (totalMs < perKnowledgeMs) {
            // 总预算不得小于单库预算，否则单库永远拿不到完整预算
            totalMs = perKnowledgeMs;
        }
        if (innerConnectTimeoutMs <= 0) {
            innerConnectTimeoutMs = 500L;
        }
        if (innerReadTimeoutMs <= 0) {
            innerReadTimeoutMs = 1200L;
        }
        if (innerReadTimeoutMs >= perKnowledgeMs) {
            // 内层必须严格小于外层，否则外层先触发、内层永远用不上
            innerReadTimeoutMs = Math.max(1L, perKnowledgeMs - 100L);
        }
        if (poolSize <= 0) {
            poolSize = 8;
        }
        if (queueCapacity < 0) {
            queueCapacity = 64;
        }
        if (keepAliveSeconds <= 0) {
            keepAliveSeconds = 60L;
        }

        boolean clamped = originalPerKnowledge != perKnowledgeMs || originalTotal != totalMs
                || originalInnerRead != innerReadTimeoutMs || originalPool != poolSize
                || originalQueue != queueCapacity || originalKeepAlive != keepAliveSeconds;
        if (clamped) {
            log.warn("[RetrievalBudgetProperties][非法配置已钳制] perKnowledgeMs={}->{} totalMs={}->{} "
                            + "innerReadTimeoutMs={}->{} poolSize={}->{} queueCapacity={}->{} keepAliveSeconds={}->{}",
                    originalPerKnowledge, perKnowledgeMs, originalTotal, totalMs, originalInnerRead,
                    innerReadTimeoutMs, originalPool, poolSize, originalQueue, queueCapacity,
                    originalKeepAlive, keepAliveSeconds);
        } else {
            log.info("[RetrievalBudgetProperties] perKnowledgeMs={} totalMs={} innerConnect={} innerRead={} "
                            + "poolSize={} queueCapacity={} keepAliveSeconds={}",
                    perKnowledgeMs, totalMs, innerConnectTimeoutMs, innerReadTimeoutMs, poolSize, queueCapacity,
                    keepAliveSeconds);
        }
    }

    /** 单路预算（纳秒），供 Future.get 使用 */
    public long perKnowledgeNanos() {
        return perKnowledgeMs * 1_000_000L;
    }

    public long totalNanos() {
        return totalMs * 1_000_000L;
    }
}