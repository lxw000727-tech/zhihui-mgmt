package cn.iocoder.yudao.module.mq.service.outbox;

import cn.iocoder.yudao.framework.mq.core.MqEventEnvelope;
import cn.iocoder.yudao.module.mq.dal.dataobject.outbox.MqOutboxDO;

/**
 * 事件传输层：把一行发件箱投到 MQ。
 *
 * <p>抽成接口是为了让状态机（{@link MqOutboxRelay}）与传输解耦：
 * 单测可以精确注入「第 n 次失败」「broker nack」这类异常，不必起真 broker。
 *
 * @author 智慧管理平台
 */
public interface MqPublisher {

    /**
     * 投递一条消息，<b>必须</b>在返回前确认 broker 已接收（publisher confirm）；
     * 确认失败要抛异常，由调用方决定重试。
     */
    void publish(MqOutboxDO row, MqEventEnvelope envelope) throws Exception;

}