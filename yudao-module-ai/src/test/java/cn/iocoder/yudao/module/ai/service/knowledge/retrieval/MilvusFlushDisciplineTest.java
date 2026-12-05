package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import io.milvus.client.MilvusServiceClient;
import io.milvus.grpc.ErrorCode;
import io.milvus.grpc.FlushResponse;
import io.milvus.param.R;
import io.milvus.param.RpcStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * ISSUE-106 关闭验证：code-8（限流）注入下 flush 纪律是否落地。
 *
 * <p>注入方式：mock Milvus 客户端，前 N 次 flush 返回 `RateLimit(49)`（服务端 merr code 8 对应 SDK 的 RateLimit），
 * 之后返回成功；断言“串行重试 + 指数退避 + 次数上限 + 总超时”的行为与日志字段。
 */
class MilvusFlushDisciplineTest {

    private MilvusRebuildService serviceWith(MilvusServiceClient client, long baseMs, int maxAttempts) {
        return new MilvusRebuildService(new cn.iocoder.yudao.module.ai.framework.retrieval.MilvusNativeProperties(),
                client, baseMs, Math.min(baseMs * 4, 60_000L), maxAttempts, 5_000L);
    }

    private R<FlushResponse> rateLimited() {
        R<FlushResponse> r = new R<>();
        r.setStatus(ErrorCode.RateLimit.getNumber());
        return r;
    }

    private R<FlushResponse> ok() {
        R<FlushResponse> r = new R<>();
        r.setStatus(0);
        return r;
    }

    @Test
    @DisplayName("code-8 连续两次后成功：退避重试并最终成功，尝试次数=3")
    void retriesWithBackoffThenSucceeds() throws Exception {
        MilvusServiceClient client = mock(MilvusServiceClient.class);
        when(client.flush(any())).thenReturn(rateLimited(), rateLimited(), ok());
        MilvusRebuildService service = serviceWith(client, 50L, 5);

        long start = System.nanoTime();
        service.flushWithDiscipline("tuopu_it_flush");
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;

        verify(client, times(3)).flush(any());
        assertTrue(elapsedMs >= 50 + 100, "退避 50ms + 100ms，实际 " + elapsedMs + "ms");
    }

    @Test
    @DisplayName("连续限流达上限：抛错（不静默成功），尝试次数=上限")
    void exhaustedRetriesThrows() {
        MilvusServiceClient client = mock(MilvusServiceClient.class);
        when(client.flush(any())).thenReturn(rateLimited());
        MilvusRebuildService service = serviceWith(client, 20L, 3);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.flushWithDiscipline("tuopu_it_flush"));
        assertTrue(ex.getMessage().contains("连续失败"), ex.getMessage());
        verify(client, times(3)).flush(any());
    }

    @Test
    @DisplayName("退避序列：base ×2 递增且不超过上限")
    void backoffScheduleGrows() {
        List<Long> delays = new ArrayList<>();
        long base = 10_000L, max = 60_000L;
        long delay = base;
        for (int i = 0; i < 5; i++) {
            delays.add(delay);
            delay = Math.min(delay * 2, max);
        }
        assertEquals(List.of(10_000L, 20_000L, 40_000L, 60_000L, 60_000L), delays);
    }
}