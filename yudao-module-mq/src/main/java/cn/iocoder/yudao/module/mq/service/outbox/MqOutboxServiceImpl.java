package cn.iocoder.yudao.module.mq.service.outbox;

import cn.iocoder.yudao.framework.common.util.monitor.TracerUtils;
import cn.iocoder.yudao.module.mq.dal.dataobject.outbox.MqOutboxDO;
import cn.iocoder.yudao.module.mq.dal.mysql.outbox.MqOutboxMapper;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import jakarta.annotation.Resource;

/**
 * 发件箱写入实现。
 *
 * <p>三件事：
 * <ol>
 *   <li>落行（幂等：唯一键冲突即视为已存在，返回既有 id）；</li>
 *   <li>记 trace，便于从消费日志串回生产请求；</li>
 *   <li>若当前在事务里，注册 afterCommit 回调触发即时投递（回滚则不触发）。</li>
 * </ol>
 *
 * @author 智慧管理平台
 */
@Slf4j
@Service
public class MqOutboxServiceImpl implements MqOutboxService {

    @Resource
    private MqOutboxMapper outboxMapper;
    @Resource
    private MqOutboxRelay relay;

    @Override
    public Long append(MqOutboxAppend append) {
        MqOutboxDO row = new MqOutboxDO();
        row.setBizType(append.getBizType());
        row.setBizId(append.getBizId() == null ? "" : append.getBizId());
        row.setEventKey(append.getEventKey());
        row.setExchangeName(append.resolveExchange());
        row.setRoutingKey(append.resolveRoutingKey());
        row.setPayload(append.getPayload());
        row.setStatus(MqOutboxDO.STATUS_PENDING);
        row.setRetryCount(0);
        // 截断到秒：MySQL DATETIME 无小数秒，带纳秒会被四舍五入到下一秒，
        // 导致刚写入的行在 `next_retry_time <= NOW()` 的扫描里被判为"未到期"而漏投一轮
        row.setNextRetryTime(java.time.LocalDateTime.now().withNano(0));
        row.setTraceId(resolveTraceId());
        // 显式带租户：生产由租户拦截器补列（列已存在则不重复追加），
        // 无拦截器的场景（单测 / 异步线程）也能拿到正确租户，避免投递器拿到 null 租户
        if (row.getTenantId() == null) {
            Long tenantId = cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.getTenantId();
            if (tenantId != null) {
                row.setTenantId(tenantId);
            }
        }
        try {
            outboxMapper.insert(row);
        } catch (DuplicateKeyException ex) {
            // 幂等命中：同一事件重复提交，取回既有行，不再重复投递
            MqOutboxDO existing = outboxMapper.selectOne(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<MqOutboxDO>()
                            .eq(MqOutboxDO::getEventKey, append.getEventKey()));
            if (existing == null) {
                // 理论上不可达（冲突说明行存在）；保守起见抛回，避免静默丢事件
                throw ex;
            }
            log.debug("[append][事件({}) 已存在，幂等跳过，id={} status={}]",
                    append.getEventKey(), existing.getId(), existing.getStatus());
            return existing.getId();
        }
        triggerAfterCommit();
        return row.getId();
    }

    /**
     * trace 优先取 MDC（Web 层写入），其次 OpenTelemetry；都取不到写空串（列 NOT NULL DEFAULT ''）
     */
    private String resolveTraceId() {
        String fromMdc = MDC.get("traceId");
        if (fromMdc != null && !fromMdc.isBlank()) {
            return fromMdc;
        }
        String fromOtel = TracerUtils.getTraceId();
        return fromOtel == null ? "" : fromOtel;
    }

    private void triggerAfterCommit() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            // 不在事务里（或事务已提交）：直接触发一次，避免等定时扫描
            relay.dispatchNowAsync();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                relay.dispatchNowAsync();
            }
        });
    }

}