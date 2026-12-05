package cn.iocoder.yudao.module.mq.service.outbox;

import cn.iocoder.yudao.module.mq.dal.dataobject.outbox.MqConsumedEventDO;
import cn.iocoder.yudao.module.mq.dal.mysql.outbox.MqConsumedEventMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * 消费幂等支撑。
 *
 * <p>约定用法（消费端）：
 * <pre>
 * &#64;Transactional
 * void onMessage(envelope) {
 *     if (!idempotent.tryAcquire(envelope.getEventKey(), GROUP)) return; // 已处理过
 *     doBusiness(envelope);
 *     idempotent.markDone(envelope.getEventKey(), GROUP, "DONE");
 * }
 * </pre>
 *
 * <p>占位行与业务在同一事务：业务抛异常则占位一起回滚，重投时能再次进入；
 * 业务成功则占位落 DONE，重投被唯一键挡住。<b>不要</b>把 tryAcquire 放在事务外，
 * 否则业务失败后占位残留，事件会被永久跳过。
 *
 * @author 拓普 ERP
 */
@Slf4j
@Service
public class MqIdempotentConsumer {

    @Resource
    private MqConsumedEventMapper consumedEventMapper;

    /**
     * 尝试占位。
     *
     * @return true = 首次处理，可以继续；false = 已处理过，直接 ack
     */
    public boolean tryAcquire(String eventKey, String consumerGroup) {
        MqConsumedEventDO row = new MqConsumedEventDO();
        row.setEventKey(eventKey);
        row.setConsumerGroup(consumerGroup);
        row.setStatus(MqConsumedEventDO.STATUS_PROCESSING);
        try {
            consumedEventMapper.insert(row);
            return true;
        } catch (DuplicateKeyException ex) {
            log.debug("[tryAcquire][eventKey={} group={} 已处理过，跳过]", eventKey, consumerGroup);
            return false;
        }
    }

    /**
     * 标记处理完成。占位行缺失说明调用顺序有误（先 markDone 后 tryAcquire），记 WARN 不抛。
     */
    public void markDone(String eventKey, String consumerGroup, String result) {
        int updated = consumedEventMapper.update(new MqConsumedEventDO()
                        .setStatus(MqConsumedEventDO.STATUS_DONE)
                        .setResult(result),
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<MqConsumedEventDO>()
                        .eq(MqConsumedEventDO::getEventKey, eventKey)
                        .eq(MqConsumedEventDO::getConsumerGroup, consumerGroup));
        if (updated != 1) {
            log.warn("[markDone][eventKey={} group={} 更新 {} 行，占位行异常]", eventKey, consumerGroup, updated);
        }
    }

}