package cn.iocoder.yudao.module.ai.service.chat.guard;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.TimeUnit;

import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.CHAT_DAILY_QUOTA_EXCEED;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.CHAT_QUOTA_UNAVAILABLE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 护栏三：每用户每日配额（Redis 计数）
 */
class AiChatQuotaServiceTest {

    private AiChatQuotaService quotaService;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        AiGuardrailProperties properties = new AiGuardrailProperties();
        ReflectionTestUtils.setField(properties, "dailyQuota", 3);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.expire(anyString(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        quotaService = new AiChatQuotaService();
        ReflectionTestUtils.setField(quotaService, "stringRedisTemplate", redisTemplate);
        ReflectionTestUtils.setField(quotaService, "properties", properties);
    }

    @Test
    @DisplayName("配额 3：前 3 次放行，第 4 次抛 CHAT_DAILY_QUOTA_EXCEED")
    void testQuotaExceed() {
        when(valueOperations.increment(anyString())).thenReturn(1L, 2L, 3L, 4L);
        quotaService.checkAndIncrement(1L, 9500L);
        quotaService.checkAndIncrement(1L, 9500L);
        quotaService.checkAndIncrement(1L, 9500L);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> quotaService.checkAndIncrement(1L, 9500L));
        assertEquals(CHAT_DAILY_QUOTA_EXCEED.getCode(), ex.getCode());
        assertTrue(ex.getMessage().contains("3 次"));
        assertTrue(ex.getMessage().contains("次日恢复"));
        verify(redisTemplate, times(1)).expire(anyString(), eq(2L), eq(TimeUnit.DAYS));
    }

    @Test
    @DisplayName("不同用户键相互隔离：A 用户超限不影响 B 用户")
    void testDifferentUsersIsolated() {
        when(valueOperations.increment(anyString())).thenReturn(1L);
        quotaService.checkAndIncrement(1L, 9500L);
        quotaService.checkAndIncrement(1L, 9501L);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations, times(2)).increment(captor.capture());
        assertNotEquals(captor.getAllValues().get(0), captor.getAllValues().get(1));
        assertTrue(captor.getAllValues().get(0).contains(":9500"));
        assertTrue(captor.getAllValues().get(1).contains(":9501"));
    }

    @Test
    @DisplayName("Redis 故障 fail-closed：返回明确业务码，不再放行")
    void testRedisFailureFailClosed() {
        when(valueOperations.increment(anyString())).thenThrow(new RuntimeException("redis down"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> quotaService.checkAndIncrement(1L, 9500L));
        assertEquals(CHAT_QUOTA_UNAVAILABLE.getCode(), ex.getCode());
    }
}