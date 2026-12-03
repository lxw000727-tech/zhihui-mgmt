package cn.iocoder.yudao.module.ai.service.knowledge;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

/**
 * L197：知识库异步切片/重建索引必须显式恢复调用方租户上下文
 */
class AiKnowledgeSegmentAsyncTenantTest {

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("异步切片：方法体执行时租户为调用方租户，执行后恢复")
    void testCreateAsync_restoresTenant() {
        TenantContextHolder.clear();
        AiKnowledgeSegmentService service = mock(AiKnowledgeSegmentService.class, CALLS_REAL_METHODS);
        AtomicReference<Long> seen = new AtomicReference<>();
        doAnswer(invocation -> {
            seen.set(TenantContextHolder.getTenantId());
            return null;
        }).when(service).createKnowledgeSegmentBySplitContent(anyLong(), anyString());

        service.createKnowledgeSegmentBySplitContentAsync(1L, 2L, "content");

        assertEquals(1L, seen.get());
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("异步重建索引：同样恢复租户上下文")
    void testReindexAsync_restoresTenant() {
        TenantContextHolder.clear();
        AiKnowledgeSegmentService service = mock(AiKnowledgeSegmentService.class, CALLS_REAL_METHODS);
        AtomicReference<Long> seen = new AtomicReference<>();
        doAnswer(invocation -> {
            seen.set(TenantContextHolder.getTenantId());
            return null;
        }).when(service).reindexKnowledgeSegmentByKnowledgeId(anyLong());

        service.reindexByKnowledgeIdAsync(1L, 9L);

        assertEquals(1L, seen.get());
        assertNull(TenantContextHolder.getTenantId());
    }
}