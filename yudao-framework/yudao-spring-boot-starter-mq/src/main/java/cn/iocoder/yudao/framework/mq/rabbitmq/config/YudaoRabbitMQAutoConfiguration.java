package cn.iocoder.yudao.framework.mq.rabbitmq.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.support.converter.DefaultJackson2JavaTypeMapper;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

/**
 * RabbitMQ 消息队列配置类
 *
 * <p>阶段二第 1 部分：给 Jackson 转换器显式限定 trusted packages。
 * Spring AMQP 默认只信任 {@code java.util}/{@code java.lang}，自定义事件类
 * （{@code cn.iocoder.yudao.*}）会被拒绝反序列化——这是防 gadget 的反序列化白名单，
 * 因此<b>只放开自家包前缀</b>，不用 {@code *}。
 *
 * @author 拓普 ERP
 */
@AutoConfiguration
@Slf4j
@ConditionalOnClass(name = "org.springframework.amqp.rabbit.core.RabbitTemplate")
public class YudaoRabbitMQAutoConfiguration {

    /**
     * 允许反序列化的包：只放信封类所在包（业务负载一律放在 payload Map 里，不另建消息类），
     * 加上 Jackson 默认的两个。白名单越窄越安全，不用 {@code *}。
     */
    private static final String[] TRUSTED_PACKAGES = {
            "cn.iocoder.yudao.framework.mq.core", "java.util", "java.lang"};

    /**
     * Jackson2JsonMessageConverter Bean：使用 jackson 序列化消息
     */
    @Bean
    public MessageConverter createMessageConverter() {
        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter();
        DefaultJackson2JavaTypeMapper typeMapper = new DefaultJackson2JavaTypeMapper();
        typeMapper.setTrustedPackages(TRUSTED_PACKAGES);
        converter.setJavaTypeMapper(typeMapper);
        return converter;
    }

}
