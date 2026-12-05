package cn.iocoder.yudao;

import cn.iocoder.yudao.framework.mq.core.MqConstants;
import cn.iocoder.yudao.framework.mq.core.MqEventEnvelope;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.mq.dal.dataobject.outbox.MqOutboxDO;
import cn.iocoder.yudao.module.mq.dal.mysql.outbox.MqOutboxMapper;
import cn.iocoder.yudao.module.mq.service.outbox.MqOutboxAppend;
import cn.iocoder.yudao.module.mq.service.outbox.MqOutboxRelay;
import cn.iocoder.yudao.module.mq.service.outbox.MqOutboxService;
import org.junit.jupiter.api.*;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 阶段二第 1 部分 live 验收：真 broker（VM tuopu-rabbitmq 4.4.1）上的投递闭环。
 *
 * <p>验证单测无法覆盖的四件事：
 * <ol>
 *   <li>交换机/绑定真实存在，publisher confirm 能拿到 ack；</li>
 *   <li>投递出的消息体能被消费端还原（信封字段 + payload 完整、类型白名单放行）；</li>
 *   <li>状态机在真库上推进到 SENT；</li>
 *   <li>同一 eventKey 重复 append 只产生一条消息。</li>
 * </ol>
 *
 * <p>注意：事务提交后会由 afterCommit 异步即时投递（immediateDispatch=true），
 * 因此断言的是<b>最终状态</b>而不是"某一次 dispatchBatch 的返回值"——
 * 手动扫描是补投兜底，与异步投递走同一个条件更新，谁抢到都行。
 *
 * <p>隔离：只用 fixture 队列 {@code tuopu_it_outbox_queue} 与 routing key {@code tuopu.it.outbox}，
 * 不碰业务队列；数据按 {@code event_key LIKE 'it-outbox-%' AND tenant_id=1} 显式过滤清理
 * （INCIDENT-002 门禁：脚本 SQL 必须显式带租户）。
 *
 * <p>默认不跑：需要 VM 开机 + RABBITMQ_PASSWORD 环境变量。命令见报告「第 1 部分」。
 */
@Tag("integration")
@SpringBootTest(classes = cn.iocoder.yudao.server.YudaoServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"local", "integration"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MqOutboxIT {

    private static final long TENANT = 1L;
    private static final String QUEUE = "tuopu_it_outbox_queue";
    private static final String ROUTING = "tuopu.it.outbox";
    private static final String EVENT_PREFIX = "it-outbox-";
    private static final long WAIT_MS = 8000;

    @Autowired
    private MqOutboxService outboxService;
    @Autowired
    private MqOutboxMapper outboxMapper;
    @Autowired
    private MqOutboxRelay relay;
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private AmqpAdmin amqpAdmin;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeAll
    void setUp() {
        jdbc.update("DELETE FROM mq_outbox WHERE tenant_id = ? AND event_key LIKE ?", TENANT, EVENT_PREFIX + "%");
        jdbc.update("DELETE FROM mq_consumed_event WHERE tenant_id = ? AND event_key LIKE ?", TENANT, EVENT_PREFIX + "%");
        amqpAdmin.declareQueue(new Queue(QUEUE, true));
        amqpAdmin.declareBinding(BindingBuilder.bind(new Queue(QUEUE))
                .to(new TopicExchange(MqConstants.EXCHANGE_TOPIC, true, false)).with(ROUTING));
        drainQueue();
        System.out.println("[outbox-it] fixture 队列已就绪：" + QUEUE + " ← " + ROUTING);
    }

    @AfterAll
    void tearDown() {
        try {
            drainQueue();
            amqpAdmin.removeBinding(BindingBuilder.bind(new Queue(QUEUE))
                    .to(new TopicExchange(MqConstants.EXCHANGE_TOPIC, true, false)).with(ROUTING));
            amqpAdmin.deleteQueue(QUEUE);
            jdbc.update("DELETE FROM mq_outbox WHERE tenant_id = ? AND event_key LIKE ?", TENANT, EVENT_PREFIX + "%");
            jdbc.update("DELETE FROM mq_consumed_event WHERE tenant_id = ? AND event_key LIKE ?", TENANT, EVENT_PREFIX + "%");
            System.out.println("[outbox-it] fixture 已清理（队列/绑定/outbox 行）");
        } catch (Exception ex) {
            System.err.println("[outbox-it] 清理失败：" + ex);
        }
    }

    @Test
    @Order(1)
    @DisplayName("提交后投递：状态推进到 SENT，broker 收到 1 条且信封完整")
    void commitDeliversToRealBroker() {
        String eventKey = EVENT_PREFIX + "deliver-1";
        Long id = appendInTx(eventKey, Map.of("node", "SHIPPED", "shipmentId", 9001));

        MqOutboxDO row = awaitStatus(id, MqOutboxDO.STATUS_SENT);
        assertEquals(MqOutboxDO.STATUS_SENT, row.getStatus(), "提交后必须投出");
        assertNotNull(row.getSentTime());
        assertNull(row.getLastError());

        Object received = rabbitTemplate.receiveAndConvert(QUEUE, 5000);
        assertNotNull(received, "broker 侧必须能收到消息");
        assertInstanceOf(MqEventEnvelope.class, received, "反序列化类型白名单必须放行自家事件类");
        MqEventEnvelope envelope = (MqEventEnvelope) received;
        assertEquals(eventKey, envelope.getEventKey());
        assertEquals(TENANT, envelope.getTenantId());
        assertEquals("shipment.status.changed", envelope.getBizType());
        assertEquals("SHIPPED", envelope.getPayload().get("node"));
        assertEquals(9001, ((Number) envelope.getPayload().get("shipmentId")).intValue());

        assertNull(rabbitTemplate.receive(QUEUE, 1500), "不应有第二条消息");
        System.out.println("[outbox-it] 投递闭环 OK：id=" + id + " eventKey=" + eventKey);
    }

    @Test
    @Order(2)
    @DisplayName("重复 append 同一 eventKey：只一行、只一条消息")
    void duplicateAppendIsIdempotent() {
        String eventKey = EVENT_PREFIX + "dup-1";
        appendInTx(eventKey, Map.of("node", "LOADED"));
        appendInTx(eventKey, Map.of("node", "LOADED"));

        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM mq_outbox WHERE tenant_id = ? AND event_key = ? AND deleted = 0",
                Long.class, TENANT, eventKey);
        assertEquals(1L, count, "同一事件不应重复入表");

        MqOutboxDO row = awaitStatusByKey(eventKey, MqOutboxDO.STATUS_SENT);
        assertNotNull(row, "事件应已投出");
        assertNotNull(rabbitTemplate.receiveAndConvert(QUEUE, 5000));
        assertNull(rabbitTemplate.receive(QUEUE, 1500), "重复 append 不应产生第二条消息");
    }

    @Test
    @Order(3)
    @DisplayName("补投兜底：手动扫描不会把已投出的事件再投一次")
    void manualScanDoesNotRedeliver() {
        String eventKey = EVENT_PREFIX + "once-1";
        Long id = appendInTx(eventKey, Map.of("node", "SIGNED"));
        awaitStatus(id, MqOutboxDO.STATUS_SENT);
        assertNotNull(rabbitTemplate.receiveAndConvert(QUEUE, 5000));

        // 再手动扫三轮：已终态的行不该被 claim 成功
        relay.dispatchBatch(50);
        relay.dispatchBatch(50);
        relay.dispatchBatch(50);
        assertNull(rabbitTemplate.receive(QUEUE, 1500), "已投出的事件不得重复投递");
        assertEquals(MqOutboxDO.STATUS_SENT, asTenant(() -> outboxMapper.selectById(id)).getStatus());
    }

    // ========== helpers ==========

    private Long appendInTx(String eventKey, Map<String, Object> payload) {
        Long previous = TenantContextHolder.getTenantId();
        TenantContextHolder.setTenantId(TENANT);
        try {
            TransactionTemplate tx = new TransactionTemplate(transactionManager);
            Long id = tx.execute(status -> outboxService.append(MqOutboxAppend.builder()
                    .bizType("shipment.status.changed")
                    .bizId("9001")
                    .eventKey(eventKey)
                    .payload(payload)
                    .routingKey(ROUTING)
                    .build()));
            assertNotNull(id);
            return id;
        } finally {
            TenantContextHolder.setTenantId(previous);
        }
    }

    /** 轮询等待状态（异步即时投递与手动扫描并发，谁抢到都算成功） */
    private MqOutboxDO awaitStatus(Long id, String expected) {
        MqOutboxDO row = null;
        long deadline = System.currentTimeMillis() + WAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            row = asTenant(() -> outboxMapper.selectById(id));
            if (row != null && expected.equals(row.getStatus())) {
                return row;
            }
            sleep();
        }
        return row;
    }

    private MqOutboxDO awaitStatusByKey(String eventKey, String expected) {
        MqOutboxDO row = null;
        long deadline = System.currentTimeMillis() + WAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            row = asTenant(() -> outboxMapper.selectOne(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<MqOutboxDO>()
                            .eq(MqOutboxDO::getEventKey, eventKey)));
            if (row != null && expected.equals(row.getStatus())) {
                return row;
            }
            sleep();
        }
        return row;
    }

    private void sleep() {
        try {
            Thread.sleep(100);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 租户拦截器在没有上下文时直接抛 NPE，IT 里每次查 mq_outbox 都要显式带租户。
     */
    private <T> T asTenant(Supplier<T> action) {
        Long previous = TenantContextHolder.getTenantId();
        TenantContextHolder.setTenantId(TENANT);
        try {
            return action.get();
        } finally {
            TenantContextHolder.setTenantId(previous);
        }
    }

    private void drainQueue() {
        try {
            while (rabbitTemplate.receive(QUEUE, 200) != null) {
                // 清空残留
            }
        } catch (Exception ignored) {
            // 队列可能不存在，忽略
        }
    }

}