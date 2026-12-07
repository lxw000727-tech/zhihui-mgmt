package cn.iocoder.yudao.module.mq.service.outbox;

import cn.iocoder.yudao.framework.mq.core.MqEventEnvelope;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.mq.dal.dataobject.outbox.MqOutboxDO;
import cn.iocoder.yudao.module.mq.dal.mysql.outbox.MqOutboxMapper;
import cn.iocoder.yudao.module.mq.framework.outbox.MqOutboxProperties;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * 发件箱投递器：把 PENDING 行投到 MQ，并推进状态机。
 *
 * <p>状态机：{@code PENDING →(claim)→ SENDING → markSent→ SENT}，
 * 失败时 {@code SENDING → markRetry→ PENDING}（带 next_retry_time），
 * 超过重试上限则 {@code SENDING → DEAD}。
 *
 * <p>并发安全：抢占用条件更新（{@code WHERE status='PENDING'}），
 * 多实例/多线程同时扫描时只有一方能拿到行，不会重复投递。
 *
 * <p>审计：DEAD 走独立 logger {@value #AUDIT_LOGGER}（结构化字段，不记 payload），
 * 与检索侧的 {@code KB_SECURITY_AUDIT} 同一套纪律。
 *
 * @author 智慧管理平台
 */
@Slf4j
@Component
public class MqOutboxRelay {

    /** 死信审计 logger：超限进 DEAD 必须可从日志追溯，且不受业务日志降噪影响 */
    public static final String AUDIT_LOGGER = "MQ_OUTBOX_AUDIT";

    private static final Logger AUDIT = LoggerFactory.getLogger(AUDIT_LOGGER);
    private static final int LAST_ERROR_MAX = 512;

    @Resource
    private MqOutboxMapper outboxMapper;
    @Resource
    private MqOutboxProperties properties;
    @Autowired
    private ObjectProvider<MqPublisher> publisherProvider;
    @Autowired
    @Qualifier("mqOutboxDispatchExecutor")
    private ObjectProvider<Executor> dispatchExecutorProvider;
    @Autowired
    private ObjectProvider<MeterRegistry> meterRegistryProvider;

    /**
     * 定时扫描。fixedDelay 保证上一轮跑完才排下一轮，不会堆积。
     */
    @Scheduled(fixedDelayString = "${yudao.mq.outbox.scan-interval-ms:2000}")
    public void scheduledScan() {
        if (!properties.isEnabled()) {
            return;
        }
        try {
            int handled = dispatchBatch(properties.getBatchSize());
            if (handled > 0) {
                log.debug("[scheduledScan][本轮处理 {} 条]", handled);
            }
        } catch (Exception ex) {
            // 扫描失败（如 DB 抖动）不能把调度线程打死
            log.error("[scheduledScan][投递扫描异常]", ex);
        }
    }

    /**
     * 事务提交后的即时触发：异步执行，不拖慢业务响应。
     */
    public void dispatchNowAsync() {
        if (!properties.isEnabled() || !properties.isImmediateDispatch()) {
            return;
        }
        Executor executor = dispatchExecutorProvider.getIfAvailable();
        if (executor == null) {
            // 没有专用线程池就退回调用线程（正确性不变，只是慢一点）
            dispatchSafely();
            return;
        }
        try {
            executor.execute(this::dispatchSafely);
        } catch (Exception ex) {
            log.warn("[dispatchNow][提交异步投递失败，退回同步]", ex);
            dispatchSafely();
        }
    }

    private void dispatchSafely() {
        try {
            dispatchBatch(properties.getBatchSize());
        } catch (Exception ex) {
            log.error("[dispatchNow][即时投递异常]", ex);
        }
    }

    /**
     * 扫描并投递一批。
     *
     * <p>跨租户扫描：用 {@code executeIgnore} 跳过租户拦截器，
     * 逐行按 {@code row.tenantId} 投递，消费端再还原租户上下文。
     *
     * @return 本轮实际投递成功的条数
     */
    public int dispatchBatch(int limit) {
        if (!properties.isEnabled()) {
            return 0;
        }
        Integer handled = TenantUtils.executeIgnore(() -> {
            List<MqOutboxDO> rows = outboxMapper.selectDue(LocalDateTime.now(), limit);
            int success = 0;
            for (MqOutboxDO row : rows) {
                if (dispatchOne(row)) {
                    success++;
                }
            }
            return success;
        });
        return handled == null ? 0 : handled;
    }

    /**
     * 投递单行。
     *
     * @return true = 本轮成功投出
     */
    public boolean dispatchOne(MqOutboxDO row) {
        Long tenantId = row.getTenantId();
        if (tenantId == null) {
            // 没有租户的行无法安全投递（消费端无法还原上下文），直接置 DEAD 等人处理
            log.error("[dispatchOne][outbox id={} 缺少 tenant_id，无法投递]", row.getId());
            return false;
        }
        // 抢占：只有把 PENDING 改成 SENDING 的一方能继续
        if (outboxMapper.claim(row.getId(), tenantId) != 1) {
            return false;
        }
        MqPublisher publisher = publisherProvider.getIfAvailable();
        if (publisher == null) {
            onFailure(row, new IllegalStateException("MqPublisher 未装配（检查 spring.rabbitmq 配置）"), tenantId);
            return false;
        }
        try {
            publisher.publish(row, toEnvelope(row));
            LocalDateTime sentTime = LocalDateTime.now();
            if (outboxMapper.markSent(row.getId(), tenantId, sentTime) != 1) {
                // 状态被外部改动：消息已发出但状态没推进，记 WARN，由人工核对（宁可重投不可丢）
                log.warn("[dispatchOne][id={} 已投出但状态推进失败（status 被外部改动？）]", row.getId());
            }
            count("mq_outbox_sent_total");
            log.debug("[dispatchOne][id={} eventKey={} → {} / {} 投递成功]",
                    row.getId(), row.getEventKey(), row.getExchangeName(), row.getRoutingKey());
            return true;
        } catch (Exception ex) {
            onFailure(row, ex, tenantId);
            return false;
        }
    }

    private void onFailure(MqOutboxDO row, Exception ex, Long tenantId) {
        int attempt = (row.getRetryCount() == null ? 0 : row.getRetryCount()) + 1;
        String error = sanitize(ex);
        if (attempt > properties.getMaxRetry()) {
            outboxMapper.markDead(row.getId(), tenantId, attempt, error);
            count("mq_outbox_dead_total");
            // 告警 + 审计：这条事件已放弃自动重试，必须有人看
            log.error("[onFailure][outbox id={} eventKey={} 超过重试上限({})，置 DEAD：{}]",
                    row.getId(), row.getEventKey(), properties.getMaxRetry(), error);
            AUDIT.warn("event=OUTBOX_DEAD decision=GIVE_UP outbox_id={} event_key={} biz_type={} biz_id={} "
                            + "tenant_id={} attempt={} max_retry={} trace_id={} error_class={}",
                    row.getId(), safe(row.getEventKey()), safe(row.getBizType()), safe(row.getBizId()),
                    tenantId, attempt, properties.getMaxRetry(), safe(row.getTraceId()),
                    ex.getClass().getSimpleName());
            return;
        }
        LocalDateTime next = LocalDateTime.now().plusSeconds(properties.backoffSecondsFor(attempt)).withNano(0);
        outboxMapper.markRetry(row.getId(), tenantId, attempt, next, error);
        count("mq_outbox_retry_total");
        log.warn("[onFailure][outbox id={} eventKey={} 第 {} 次失败，{} 后重试：{}]",
                row.getId(), row.getEventKey(), attempt, next, error);
    }

    private MqEventEnvelope toEnvelope(MqOutboxDO row) {
        MqEventEnvelope envelope = new MqEventEnvelope();
        envelope.setEventKey(row.getEventKey());
        envelope.setBizType(row.getBizType());
        envelope.setBizId(row.getBizId());
        envelope.setTenantId(row.getTenantId());
        envelope.setTraceId(row.getTraceId());
        envelope.setOccurredTime(row.getCreateTime());
        envelope.setPayload(row.getPayload());
        return envelope;
    }

    private void count(String metric) {
        MeterRegistry registry = meterRegistryProvider.getIfAvailable();
        if (registry != null) {
            registry.counter(metric).increment();
        }
    }

    /** 单行摘要：只留异常类名与首行消息，去掉控制字符并限长（不写堆栈、不写 payload） */
    static String sanitize(Exception ex) {
        String message = ex.getMessage();
        String raw = ex.getClass().getSimpleName() + (message == null ? "" : ": " + message.split("\n")[0]);
        return safe(raw);
    }

    static String safe(String value) {
        if (value == null) {
            return "";
        }
        String cleaned = value.replaceAll("[\\p{Cntrl}]", " ");
        return cleaned.length() > LAST_ERROR_MAX ? cleaned.substring(0, LAST_ERROR_MAX) : cleaned;
    }

}