package cn.iocoder.yudao.module.mq.framework.outbox;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 发件箱投递器配置（{@code yudao.mq.outbox.*}）。
 *
 * <p>退避策略刻意做成配置项而不是硬编码：不同业务的失败代价不同，
 * 发运通知可以激进重试，知识库同步要更保守。
 *
 * @author 拓普 ERP
 */
@ConfigurationProperties(prefix = "yudao.mq.outbox")
@Data
public class MqOutboxProperties {

    /**
     * 总开关。关掉后不发不收，但 outbox 行照样落库（数据不丢，恢复后补投）
     */
    private boolean enabled = true;

    /**
     * 是否在事务提交后立即触发一次投递（不等定时扫描）
     */
    private boolean immediateDispatch = true;

    /**
     * 每次扫描最多捞多少行
     */
    private int batchSize = 50;

    /**
     * 最大重试次数，超过即置 DEAD
     */
    private int maxRetry = 5;

    /**
     * 第 n 次失败后的等待秒数（下标从 0 开始）。长度可小于 maxRetry，缺省取最后一个值
     */
    private List<Integer> backoffSeconds = new ArrayList<>(List.of(10, 30, 120, 600, 1800));

    /**
     * 扫描间隔（毫秒）
     */
    private long scanIntervalMs = 2000;

    /**
     * publisher confirm 等待超时（毫秒）
     */
    private long confirmTimeoutMs = 3000;

    /**
     * 投递线程数（单实例内并发投递，顺序由 exchange 侧保证，不靠这里）
     */
    private int dispatchThreads = 2;

    /**
     * 取第 attempt 次（从 1 开始）失败后的退避秒数
     */
    public int backoffSecondsFor(int attempt) {
        if (backoffSeconds == null || backoffSeconds.isEmpty()) {
            return 10;
        }
        int idx = Math.min(Math.max(attempt - 1, 0), backoffSeconds.size() - 1);
        return Math.max(1, backoffSeconds.get(idx));
    }

    /**
     * 钳制非法值，启动时调用一次，避免运行期出现 0 或负数导致的忙循环
     */
    public void validateAndClamp() {
        if (batchSize <= 0) {
            batchSize = 50;
        }
        if (maxRetry < 0) {
            maxRetry = 0;
        }
        if (scanIntervalMs < 200) {
            scanIntervalMs = 200;
        }
        if (confirmTimeoutMs < 200) {
            confirmTimeoutMs = 200;
        }
        if (dispatchThreads <= 0) {
            dispatchThreads = 1;
        }
        if (backoffSeconds == null || backoffSeconds.isEmpty()) {
            backoffSeconds = new ArrayList<>(List.of(10));
        }
    }

}