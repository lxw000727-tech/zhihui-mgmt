package cn.iocoder.yudao.module.ai.service.chat.guard;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.TimeUnit;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.CHAT_DAILY_QUOTA_EXCEED;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.CHAT_QUOTA_UNAVAILABLE;

/**
 * 护栏三：每用户每自然日 AI 问答配额。
 *
 * 计数落点：Redis 原子 INCR。键 `ai:quota:{tenantId}:{yyyyMMdd}:{userId}`，首次计数设置 2 天过期。
 * 选择 Redis 而非审计表：配额是高频计数，Redis INCR 原子且不污染业务库；自然日按应用服务器时区（Asia/Shanghai）。
 * 上线硬化：Redis 不可用时改为 fail-closed——拒绝本次调用并落 AUDIT 标记，不再降级放行。
 * 理由：本系统登录令牌本身存 Redis，Redis 故障时系统整体已不可用；降级计数又继承不了当日已用数，口径不严。
 */
@Slf4j
@Service
public class AiChatQuotaService {

    private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final String KEY_PREFIX = "ai:quota:";

    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private AiGuardrailProperties properties;

    /**
     * 校验并累加一次问答请求；超限或配额存储不可用时抛业务异常。
     */
    public void checkAndIncrement(Long tenantId, Long userId) {
        String key = KEY_PREFIX + tenantId + ":" + LocalDate.now().format(DAY_FMT) + ":" + userId;
        try {
            Long count = stringRedisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                stringRedisTemplate.expire(key, 2, TimeUnit.DAYS);
            }
            if (count != null && count > properties.getDailyQuota()) {
                throw exception(CHAT_DAILY_QUOTA_EXCEED, properties.getDailyQuota());
            }
        } catch (cn.iocoder.yudao.framework.common.exception.ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            // 上线硬化：fail-closed。error 日志 + AUDIT 标记（不打印 Redis 地址/凭据等敏感信息）
            log.error("[checkAndIncrement][AUDIT][配额存储不可用，fail-closed 拒绝] tenant({}) user({}) key({})",
                    tenantId, userId, key, ex);
            throw exception(CHAT_QUOTA_UNAVAILABLE);
        }
    }
}