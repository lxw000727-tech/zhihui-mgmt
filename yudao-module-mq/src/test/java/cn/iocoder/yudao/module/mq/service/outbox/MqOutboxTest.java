package cn.iocoder.yudao.module.mq.service.outbox;

import cn.iocoder.yudao.framework.mq.core.MqConstants;
import cn.iocoder.yudao.framework.mq.core.MqEventEnvelope;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.mq.dal.dataobject.outbox.MqOutboxDO;
import cn.iocoder.yudao.module.mq.dal.mysql.outbox.MqOutboxMapper;
import cn.iocoder.yudao.module.mq.framework.outbox.MqOutboxProperties;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 发件箱核心行为（阶段二第 1 部分验收项）。
 *
 * <p>四个必测场景 + 三条补充：
 * <ol>
 *   <li>事务回滚 → 不落行、不投递；</li>
 *   <li>事务提交 → 恰投递一次（重复扫描不再投）；</li>
 *   <li>投递失败 → 退避重试（retry_count 递增、next_retry_time 后移）；</li>
 *   <li>超过上限 → DEAD（不再自动重试）；</li>
 *   <li>append 幂等（同 eventKey 只一行）；</li>
 *   <li>claim 互斥（同一行不会被两个投递者投两次）；</li>
 *   <li>消费幂等台账（同 eventKey 只处理一次）。</li>
 * </ol>
 *
 * <p>用 {@code @MockitoBean} 替身传输层，断言"投了几次"而不是"broker 收到了什么"，
 * 真 broker 的连通性由第 1 部分的 live 核验与后续部分覆盖。
 */
@Import({MqOutboxServiceImpl.class, MqOutboxRelay.class, MqIdempotentConsumer.class})
@EnableConfigurationProperties(MqOutboxProperties.class)
class MqOutboxTest extends BaseDbUnitTest {

    private static final long TENANT = 1L;

    @Resource
    private MqOutboxService outboxService;
    @Resource
    private MqOutboxMapper outboxMapper;
    @Resource
    private MqOutboxRelay relay;
    @Resource
    private MqIdempotentConsumer idempotentConsumer;
    @Resource
    private MqOutboxProperties properties;
    @Resource
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private MqPublisher publisher;

    // ========== 1) 回滚不投递 ==========

    @Test
    @DisplayName("事务回滚：outbox 行一起回滚，不落库更不投递")
    void rollback_leavesNothing() throws Exception {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        assertThrows(IllegalStateException.class, () -> tx.execute(status -> {
            outboxService.append("shipment.status.changed", "1001", "evt-rollback", Map.of("node", "LOADED"));
            throw new IllegalStateException("业务失败，整笔回滚");
        }));

        assertEquals(0, countAll(), "回滚后不应残留 outbox 行");
        assertEquals(0, relay.dispatchBatch(10), "无行可投");
        verify(publisher, never()).publish(any(), any());
    }

    // ========== 2) 提交后恰投递一次 ==========

    @Test
    @DisplayName("事务提交：投递一次，状态 SENT，重复扫描不再投")
    void commit_dispatchesExactlyOnce() throws Exception {
        Long id = appendInTx("evt-once");

        assertEquals(1, relay.dispatchBatch(10));
        verify(publisher, times(1)).publish(any(), any());

        MqOutboxDO row = outboxMapper.selectById(id);
        assertEquals(MqOutboxDO.STATUS_SENT, row.getStatus());
        assertNotNull(row.getSentTime());

        // 再扫一轮：已终态，不重复投
        assertEquals(0, relay.dispatchBatch(10));
        verify(publisher, times(1)).publish(any(), any());
    }

    @Test
    @DisplayName("投递内容：信封带租户/事件键/负载，routing key 默认按 bizType 拼")
    void envelopeCarriesTenantAndPayload() throws Exception {
        appendInTx("evt-envelope");
        relay.dispatchBatch(10);

        ArgumentCaptor<MqOutboxDO> rowCaptor = ArgumentCaptor.forClass(MqOutboxDO.class);
        ArgumentCaptor<MqEventEnvelope> envCaptor = ArgumentCaptor.forClass(MqEventEnvelope.class);
        verify(publisher).publish(rowCaptor.capture(), envCaptor.capture());

        MqOutboxDO row = rowCaptor.getValue();
        assertEquals(MqConstants.EXCHANGE_TOPIC, row.getExchangeName());
        assertEquals("tuopu.mq.shipment.status.changed", row.getRoutingKey());

        MqEventEnvelope envelope = envCaptor.getValue();
        assertEquals("evt-envelope", envelope.getEventKey());
        assertEquals(TENANT, envelope.getTenantId());
        assertEquals("LOADED", envelope.getPayload().get("node"));
    }

    // ========== 3) 失败重试 ==========

    @Test
    @DisplayName("投递失败：回到 PENDING，retry_count+1，下次时间后移，错误摘要落库")
    void publishFailure_schedulesRetry() throws Exception {
        doThrow(new IllegalStateException("broker down")).when(publisher).publish(any(), any());
        Long id = appendInTx("evt-retry");

        assertEquals(0, relay.dispatchBatch(10));

        MqOutboxDO row = outboxMapper.selectById(id);
        assertEquals(MqOutboxDO.STATUS_PENDING, row.getStatus());
        assertEquals(1, row.getRetryCount());
        assertTrue(row.getLastError().contains("broker down"), "错误摘要要可读：" + row.getLastError());
        assertTrue(row.getNextRetryTime().isAfter(LocalDateTime.now()), "下次投递时间必须后移");
        verify(publisher, times(1)).publish(any(), any());

        // 未到期的行不会被下一轮扫到
        assertEquals(0, relay.dispatchBatch(10));
        verify(publisher, times(1)).publish(any(), any());
    }

    // ========== 4) 超限 DEAD ==========

    @Test
    @DisplayName("超过重试上限：置 DEAD，不再自动重试")
    void exceedMaxRetry_goesDead() throws Exception {
        doThrow(new IllegalStateException("broker down")).when(publisher).publish(any(), any());
        // max_retry=5（配置），已失败 5 次 → 本次是第 6 次，超过上限
        MqOutboxDO row = insertPending("evt-dead", properties.getMaxRetry());

        assertFalse(relay.dispatchOne(row));

        MqOutboxDO after = outboxMapper.selectById(row.getId());
        assertEquals(MqOutboxDO.STATUS_DEAD, after.getStatus());
        assertEquals(properties.getMaxRetry() + 1, after.getRetryCount());
        assertNotNull(after.getLastError());

        // DEAD 行不会被扫描重投
        assertEquals(0, relay.dispatchBatch(10));
    }

    // ========== 5) append 幂等 ==========

    @Test
    @DisplayName("append 幂等：同一 eventKey 两次调用只一行，返回同一 id")
    void append_isIdempotent() throws Exception {
        Long first = appendInTx("evt-dup");
        Long second = appendInTx("evt-dup");

        assertEquals(first, second);
        assertEquals(1, countAll(), "同一事件不应重复入表");
        assertEquals(1, relay.dispatchBatch(10));
        verify(publisher, times(1)).publish(any(), any());
    }

    // ========== 6) claim 互斥 ==========

    @Test
    @DisplayName("claim 互斥：已投出的行不会被第二个投递者再投")
    void claim_isExclusive() throws Exception {
        appendInTx("evt-claim");
        assertEquals(1, relay.dispatchBatch(10));

        MqOutboxDO sent = outboxMapper.selectList(null).get(0);
        assertFalse(relay.dispatchOne(sent), "终态行的 claim 必须失败");
        verify(publisher, times(1)).publish(any(), any());
    }

    // ========== 7) 消费幂等 ==========

    @Test
    @DisplayName("消费幂等台账：同 eventKey 同消费组只放行一次")
    void consumerIdempotency_allowsOnce() {
        assertTrue(idempotentConsumer.tryAcquire("evt-consume", "shipment-notify"));
        assertFalse(idempotentConsumer.tryAcquire("evt-consume", "shipment-notify"));
        // 不同消费组互不影响
        assertTrue(idempotentConsumer.tryAcquire("evt-consume", "another-group"));

        idempotentConsumer.markDone("evt-consume", "shipment-notify", "DONE");
    }

    // ========== helpers ==========

    private Long appendInTx(String eventKey) {
        // 模拟业务线程：有租户上下文（生产由 Web 拦截器设置），append 应把它写进行里
        Long previous = cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.getTenantId();
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(TENANT);
        try {
            TransactionTemplate tx = new TransactionTemplate(transactionManager);
            Long id = tx.execute(status -> outboxService.append("shipment.status.changed", "1001", eventKey,
                    Map.of("node", "LOADED")));
            assertNotNull(id);
            return id;
        } finally {
            cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(previous);
        }
    }

    /** 直接造一行 PENDING 且已失败 retryCount 次的数据，绕开投递器去测边界 */
    private MqOutboxDO insertPending(String eventKey, int retryCount) {
        MqOutboxDO row = new MqOutboxDO();
        row.setBizType("shipment.status.changed");
        row.setBizId("1001");
        row.setEventKey(eventKey);
        row.setExchangeName(MqConstants.EXCHANGE_TOPIC);
        row.setRoutingKey(MqConstants.routingKey("shipment.status.changed"));
        row.setPayload(Map.of("node", "LOADED"));
        row.setStatus(MqOutboxDO.STATUS_PENDING);
        row.setRetryCount(retryCount);
        row.setNextRetryTime(LocalDateTime.now().minusSeconds(1));
        row.setTraceId("");
        row.setTenantId(TENANT);
        outboxMapper.insert(row);
        return row;
    }

    private long countAll() {
        return outboxMapper.selectCount(null);
    }

}