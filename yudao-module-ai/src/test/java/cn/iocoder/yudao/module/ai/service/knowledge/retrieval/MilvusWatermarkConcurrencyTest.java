package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import io.milvus.client.MilvusServiceClient;
import io.milvus.param.R;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 阶段二第 3 部分门禁项：<b>同库并发下旧事件后写不得覆盖新数据、水位不得回退</b>。
 *
 * <p>用内存 H2 + mock Milvus 客户端跑真实的 {@link MilvusSyncService}：
 * 排序键判重/判旧、条件推进水位都是被测代码本身，不是替身。
 *
 * <p>并发语义：真正的互斥由消费端的串行域（一致性哈希分片 + 单消费者 + 分布式锁）保证；
 * 这里用 {@link SerialGuard} 的同步实现模拟同一串行域，验证「串行之后结果确定」。
 */
class MilvusWatermarkConcurrencyTest {

    private static final long TENANT = 1L;
    private static final long KNOWLEDGE = 3L;
    private static final long SEGMENT = 880001L;

    private JdbcTemplate jdbc;
    private MilvusSyncService sync;

    @BeforeEach
    void setUp() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:wm_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE ai_kb_milvus_sync_watermark ("
                + " id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant_id BIGINT NOT NULL, knowledge_id BIGINT NOT NULL,"
                + " perm_version BIGINT NOT NULL, segment_updated_at BIGINT NOT NULL, event_id VARCHAR(64),"
                + " UNIQUE (tenant_id, knowledge_id))");
        jdbc.execute("CREATE TABLE ai_kb_milvus_tombstone ("
                + " id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant_id BIGINT NOT NULL, knowledge_id BIGINT NOT NULL,"
                + " segment_id BIGINT NOT NULL, perm_version BIGINT NOT NULL, segment_updated_at BIGINT NOT NULL,"
                + " event_id VARCHAR(64), expire_time DATETIME, UNIQUE (segment_id))");

        MilvusServiceClient client = mock(MilvusServiceClient.class);
        when(client.upsert(any())).thenReturn(okMutation());
        when(client.delete(any(io.milvus.param.dml.DeleteParam.class))).thenReturn(okMutation());
        sync = new MilvusSyncService(jdbc, client, "tuopu_it_watermark");
    }

    @Test
    @DisplayName("旧事件后到：STALE_REJECTED，水位保持新值，不回退")
    void staleEventAfterNewDoesNotRegressWatermark() throws Exception {
        MilvusSyncService.SyncOutcome first = sync.applyUpsert(
                event(2L, 2000L, "e2"), payload());
        assertEquals(MilvusSyncService.SyncOutcome.APPLIED, first);

        MilvusSyncService.SyncOutcome second = sync.applyUpsert(
                event(1L, 1000L, "e1"), payload());
        assertEquals(MilvusSyncService.SyncOutcome.STALE_REJECTED, second, "旧事件必须被拒绝");

        MilvusSyncService.Watermark wm = sync.loadWatermark(TENANT, KNOWLEDGE);
        assertEquals(2L, wm.getPermVersion());
        assertEquals(2000L, wm.getSegmentUpdatedAt());
        assertEquals("e2", wm.getEventId());
    }

    @Test
    @DisplayName("同一事件重复投递：DUPLICATE_IGNORED（幂等），不重复写")
    void duplicateEventIsIgnored() throws Exception {
        MilvusSyncService.SyncEvent event = event(3L, 3000L, "e3");
        assertEquals(MilvusSyncService.SyncOutcome.APPLIED, sync.applyUpsert(event, payload()));
        assertEquals(MilvusSyncService.SyncOutcome.DUPLICATE_IGNORED, sync.applyUpsert(event, payload()));
    }

    @Test
    @DisplayName("同库并发（串行域内）：新事件先落，旧事件后到被拒；水位只前进")
    void concurrentSameKnowledgeKeepsNewer() throws Exception {
        // 模拟串行域：与生产同一语义（同键串行），确保结果与调度顺序无关
        SerialGuard guard = new SerialGuard() {
            @Override
            public synchronized <T> T shared(String scope, ThrowingSupplier<T> action) throws Exception {
                return action.get();
            }

            @Override
            public synchronized <T> T exclusive(String scope, ThrowingSupplier<T> action) throws Exception {
                return action.get();
            }
        };
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            var newer = pool.submit(() -> {
                start.await();
                return guard.shared("1:3", () -> sync.applyUpsert(event(5L, 5000L, "e5"), payload()));
            });
            var older = pool.submit(() -> {
                start.await();
                return guard.shared("1:3", () -> sync.applyUpsert(event(4L, 4000L, "e4"), payload()));
            });
            start.countDown();
            MilvusSyncService.SyncOutcome a = newer.get(10, TimeUnit.SECONDS);
            MilvusSyncService.SyncOutcome b = older.get(10, TimeUnit.SECONDS);

            // 先跑的那条 APPLIED，后跑的那条必然是 DUPLICATE 或 STALE（串行 + 排序键）
            assertTrue(a == MilvusSyncService.SyncOutcome.APPLIED || a == MilvusSyncService.SyncOutcome.STALE_REJECTED,
                    "结果只能是 APPLIED/STALE，实际 " + a);
            assertTrue(b == MilvusSyncService.SyncOutcome.APPLIED || b == MilvusSyncService.SyncOutcome.STALE_REJECTED
                            || b == MilvusSyncService.SyncOutcome.DUPLICATE_IGNORED,
                    "结果只能是 APPLIED/STALE/DUPLICATE，实际 " + b);

            MilvusSyncService.Watermark wm = sync.loadWatermark(TENANT, KNOWLEDGE);
            assertEquals(5L, wm.getPermVersion(), "水位必须是更新的事件（5）");
            assertEquals(5000L, wm.getSegmentUpdatedAt());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("删除事件推进水位后，旧 upsert 不能把数据写回来")
    void deleteThenStaleUpsertIsRejected() throws Exception {
        assertEquals(MilvusSyncService.SyncOutcome.TOMBSTONED,
                sync.applyDelete(event(6L, 6000L, "d6")));

        MilvusSyncService.SyncOutcome staleUpsert = sync.applyUpsert(event(5L, 5000L, "e5"), payload());
        assertEquals(MilvusSyncService.SyncOutcome.STALE_REJECTED, staleUpsert);
        assertTrue(sync.hasTombstone(SEGMENT), "墓碑应保留，供重建判定");
    }

    private R<io.milvus.grpc.MutationResult> okMutation() {
        R<io.milvus.grpc.MutationResult> r = new R<>();
        r.setStatus(0);
        return r;
    }

    private MilvusSyncService.SyncEvent event(long perm, long updatedAt, String eventId) {
        return new MilvusSyncService.SyncEvent(TENANT, KNOWLEDGE, SEGMENT,
                MilvusSyncService.EventType.UPSERT, perm, updatedAt, eventId);
    }

    private MilvusSyncService.UpsertPayload payload() {
        return new MilvusSyncService.UpsertPayload(List.of(0.1f, 0.2f), true, List.of());
    }

}