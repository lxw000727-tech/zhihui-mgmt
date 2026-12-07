package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

/**
 * 知识库索引同步的「串行域」守卫。
 *
 * <p>阶段二第 3 部分的门禁要求：增量同步、全量重建、重试/补偿与运维手动入口
 * <b>必须处在同一个串行域</b>，否则重建与增量并发会互相覆盖。
 *
 * <p>职责分工：
 * <ul>
 *   <li>同一 {@code (tenant, knowledge)} 的增量事件 → 一致性哈希分片 + 单消费者 + 该库的分布式锁；</li>
 *   <li>全量重建 → 全局<b>写锁</b>，增量持有全局<b>读锁</b>，两者互斥（读写锁天然支持增量之间并行）。</li>
 * </ul>
 *
 * @author 智慧管理平台
 */
public interface SerialGuard {

    /** 全局锁名：重建持写锁，增量持读锁 */
    String GLOBAL_LOCK = "kb:sync:global";

    /**
     * 以「增量」身份执行（全局读锁）
     */
    <T> T shared(String knowledgeScope, ThrowingSupplier<T> action) throws Exception;

    /**
     * 以「重建/补偿/运维」身份执行（全局写锁，独占）
     */
    <T> T exclusive(String scope, ThrowingSupplier<T> action) throws Exception;

    /** 无锁实现：单测与非 Spring 场景沿用旧行为 */
    static SerialGuard noop() {
        return new SerialGuard() {
            @Override
            public <T> T shared(String knowledgeScope, ThrowingSupplier<T> action) throws Exception {
                return action.get();
            }

            @Override
            public <T> T exclusive(String scope, ThrowingSupplier<T> action) throws Exception {
                return action.get();
            }
        };
    }

    @FunctionalInterface
    interface ThrowingSupplier<T> {
        T get() throws Exception;
    }

}