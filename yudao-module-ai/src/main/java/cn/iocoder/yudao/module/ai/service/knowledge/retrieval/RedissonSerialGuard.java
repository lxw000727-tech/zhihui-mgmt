package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RReadWriteLock;
import org.redisson.api.RedissonClient;

import java.util.concurrent.TimeUnit;

/**
 * 基于 Redisson 的串行域实现（跨进程生效，不依赖 JVM 锁）。
 *
 * @author 智慧管理平台
 */
@Slf4j
public class RedissonSerialGuard implements SerialGuard {

    /** 锁等待上限：拿不到就让调用方重试（消费端抛异常 → MQ 重试） */
    private static final long WAIT_MS = 5000;
    /** 锁租期：比单条同步耗时长，避免长向量化把锁提前放掉 */
    private static final long LEASE_MS = 120000;

    private final RedissonClient redissonClient;

    public RedissonSerialGuard(RedissonClient redissonClient) {
        this.redissonClient = redissonClient;
    }

    @Override
    public <T> T shared(String knowledgeScope, ThrowingSupplier<T> action) throws Exception {
        RReadWriteLock global = redissonClient.getReadWriteLock(GLOBAL_LOCK);
        RLock readLock = global.readLock();
        RLock scopeLock = knowledgeScope == null ? null
                : redissonClient.getLock("kb:sync:" + knowledgeScope);
        boolean readLocked = false;
        boolean scopeLocked = false;
        try {
            if (!readLock.tryLock(WAIT_MS, LEASE_MS, TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("全量重建进行中，增量同步让行（稍后重试）");
            }
            readLocked = true;
            if (scopeLock != null) {
                if (!scopeLock.tryLock(WAIT_MS, LEASE_MS, TimeUnit.MILLISECONDS)) {
                    throw new IllegalStateException("同一知识库有并发同步，稍后重试 scope=" + knowledgeScope);
                }
                scopeLocked = true;
            }
            return action.get();
        } finally {
            if (scopeLocked && scopeLock.isHeldByCurrentThread()) {
                scopeLock.unlock();
            }
            if (readLocked && readLock.isHeldByCurrentThread()) {
                readLock.unlock();
            }
        }
    }

    @Override
    public <T> T exclusive(String scope, ThrowingSupplier<T> action) throws Exception {
        RReadWriteLock global = redissonClient.getReadWriteLock(GLOBAL_LOCK);
        RLock writeLock = global.writeLock();
        if (!writeLock.tryLock(WAIT_MS, LEASE_MS, TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("另一个重建/补偿任务进行中，本次不并行执行 scope=" + scope);
        }
        try {
            log.info("[serial-guard][exclusive] scope={} 已进入独占区", scope);
            return action.get();
        } finally {
            if (writeLock.isHeldByCurrentThread()) {
                writeLock.unlock();
            }
        }
    }

}