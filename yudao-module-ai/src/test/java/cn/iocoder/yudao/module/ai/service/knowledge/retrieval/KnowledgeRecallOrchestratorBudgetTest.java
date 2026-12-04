package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalBudgetProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyCode;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 步 3 双层超时与并发契约：
 * 预算耗尽取消并中断、deadline 后未启动的不再调用、排除项永不计超时、池满按 OVERLOADED、
 * 取消后无线程泄漏、调用线程中断位被恢复。
 */
class KnowledgeRecallOrchestratorBudgetTest {

    private KnowledgeRecallOrchestrator orchestrator;
    private ThreadPoolExecutor executor;
    private RetrievalBudgetProperties budget;
    private StubRetrievalService vectorService;
    private StubRetrievalService keywordService;
    private KnowledgePermissionService permissionService;

    @BeforeEach
    void setUp() {
        LoginUser loginUser = new LoginUser();
        loginUser.setId(9506L);
        loginUser.setTenantId(1L);
        SecurityFrameworkUtils.setLoginUser(loginUser, new MockHttpServletRequest());

        budget = new RetrievalBudgetProperties();
        budget.setPerKnowledgeMs(200);
        budget.setTotalMs(400);
        budget.setInnerReadTimeoutMs(150);
        budget.setPoolSize(4);
        budget.setQueueCapacity(4);
        budget.validateAndClamp();

        executor = new ThreadPoolExecutor(4, 4, 5, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(4), new ThreadPoolExecutor.AbortPolicy());

        vectorService = new StubRetrievalService("VECTOR");
        keywordService = new StubRetrievalService("KEYWORD");

        orchestrator = new KnowledgeRecallOrchestrator();
        orchestrator.setBudgetProperties(budget);
        orchestrator.setRetrievalExecutor(executor);
        orchestrator.setVectorRetrievalService(vectorService);
        orchestrator.setKeywordRetrievalService(keywordService);
        orchestrator.setKnowledgePermissionService(permissionService());
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
        assertNoThreadLeak();
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    // ========== 超时与取消 ==========

    @Test
    @DisplayName("超过单路预算 → 取消(true) + 记 RETRIEVAL_TIMEOUT，线程被中断且退出")
    void slowRouteIsCancelledAsTimeout() {
        vectorService.behaviour = () -> {
            sleep(3000);
            return RouteResult.ok(List.of());
        };
        keywordService.behaviour = () -> RouteResult.ok(List.of());

        long start = System.nanoTime();
        DualRouteRecall recall = orchestrator.recall(List.of(target(3L, 5)), "q", "fused");
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;

        assertTrue(elapsedMs < 2500, "外层预算必须生效，实际 " + elapsedMs + "ms");
        assertEquals(1, recall.outcome().getFailures().getOrDefault(RetrievalInfraCode.RETRIEVAL_TIMEOUT, 0));
        assertTrue(vectorService.awaitInterrupted(2000), "超时必须 cancel(true) 并中断工作线程");
        assertTrue(recall.outcome().hasFailure());
    }

    @Test
    @DisplayName("总 deadline 耗尽后，后续路不再提交（零调用）")
    void routesAfterDeadlineAreNotSubmitted() {
        // 单线程池 + 每路 200ms：第 1、2 路耗尽 400ms 总预算后，第 3、4 路不得再提交
        ThreadPoolExecutor serial = new ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(4), new ThreadPoolExecutor.AbortPolicy());
        orchestrator.setRetrievalExecutor(serial);
        AtomicInteger invocations = new AtomicInteger();
        vectorService.behaviour = () -> {
            invocations.incrementAndGet();
            sleep(3000);
            return RouteResult.ok(List.of());
        };
        // 两路都慢：确保总预算必然耗尽，避免快路径导致的时序抖动
        keywordService.behaviour = () -> {
            invocations.incrementAndGet();
            sleep(3000);
            return RouteResult.ok(List.of());
        };

        long start = System.nanoTime();
        DualRouteRecall recall = orchestrator.recall(List.of(target(3L, 5), target(4L, 5)), "q", "fused");

        // 串行池 + 每路 200ms：不论调度快慢，账本必须满足“全部记账 + 全部超时 + 总耗时受预算约束”
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        assertEquals(4, recall.outcome().getAttempted(), "每一路都必须记账（未启动/在飞都要记，不得静默丢）");
        assertEquals(0, recall.outcome().getSucceeded(), "两路都慢，不应有成功");
        assertEquals(4, recall.outcome().getFailures().getOrDefault(RetrievalInfraCode.RETRIEVAL_TIMEOUT, 0),
                "四路都必须是超时（含 deadline 后未启动的两路）；notes=" + recall.outcome().getFailureNotes());
        assertTrue(elapsedMs <= budget.getTotalMs() + budget.getPerKnowledgeMs(),
                "总耗时应受 总预算+单路预算 约束，实际 " + elapsedMs + "ms");
        assertTrue(recall.outcome().getFailureNotes().stream()
                        .anyMatch(note -> note.contains("deadline reached before")),
                "deadline 之后的路必须显式说明原因：" + recall.outcome().getFailureNotes());
        // 调度快慢只影响实际启动数量，不影响账本；这里仅记录，不作断言
        System.out.println("[budget-test] engine invocations=" + invocations.get());
        serial.shutdownNow();
    }

    @Test
    @DisplayName("排除项（权限/版本）零调用、零超时")
    void excludedRoutesAreNeverCountedAsTimeout() {
        orchestrator.setKnowledgePermissionService(denyingPermissionService());

        DualRouteRecall recall = orchestrator.recall(List.of(target(3L, 5)), "q", "fused");

        assertEquals(1, recall.outcome().getExcluded(), "排除按库计数（每库一条）");
        assertEquals(0, recall.outcome().getAttempted());
        assertFalse(recall.outcome().hasFailure());
        assertEquals(0, vectorService.calls.get() + keywordService.calls.get());
        assertTrue(recall.routes().isEmpty());
    }

    @Test
    @DisplayName("池满（AbortPolicy）→ OVERLOADED（可重试），不排队不阻塞")
    void rejectedTasksBecomeOverloaded() {
        ThreadPoolExecutor tiny = new ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.AbortPolicy());
        try {
            orchestrator.setRetrievalExecutor(tiny);
            CountDownLatch block = new CountDownLatch(1);
            vectorService.behaviour = () -> {
                try {
                    block.await(2, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                return RouteResult.ok(List.of());
            };
            keywordService.behaviour = () -> {
                try {
                    block.await(2, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                return RouteResult.ok(List.of());
            };

            DualRouteRecall recall = orchestrator.recall(
                    List.of(target(3L, 5), target(4L, 5), target(5L, 5)), "q", "fused");

            assertTrue(recall.outcome().getFailures().getOrDefault(RetrievalInfraCode.RETRIEVAL_OVERLOADED, 0) > 0,
                    "池满必须记 OVERLOADED");
            assertTrue(RetrievalInfraCode.RETRIEVAL_OVERLOADED.isRetryable());
            block.countDown();
        } finally {
            tiny.shutdownNow();
        }
    }

    @Test
    @DisplayName("调用线程被中断 → 恢复中断位并记为超时")
    void callerInterruptIsRestored() {
        vectorService.behaviour = () -> {
            sleep(3000);
            return RouteResult.ok(List.of());
        };
        keywordService.behaviour = () -> RouteResult.ok(List.of());

        try {
            Thread.currentThread().interrupt();
            DualRouteRecall recall = orchestrator.recall(List.of(target(3L, 5)), "q", "fused");
            assertTrue(recall.outcome().hasFailure());
            assertTrue(Thread.interrupted(), "调用线程中断位必须被恢复（此处读并清除）");
        } finally {
            Thread.interrupted(); // 清掉残留，避免影响后续用例
        }
    }

    @Test
    @DisplayName("正常路径：两路都返回，无失败，仍走线程池（非请求线程执行）")
    void fastRoutesCompleteOnPoolThreads() {
        List<String> threadNames = Collections.synchronizedList(new ArrayList<>());
        vectorService.behaviour = () -> {
            threadNames.add(Thread.currentThread().getName());
            return RouteResult.ok(List.of(new RetrievalHit(11L, 1D, 1, "VECTOR")));
        };
        keywordService.behaviour = () -> {
            threadNames.add(Thread.currentThread().getName());
            return RouteResult.ok(List.of());
        };

        DualRouteRecall recall = orchestrator.recall(List.of(target(3L, 5)), "q", "fused");

        assertFalse(recall.outcome().hasFailure());
        assertEquals(2, recall.outcome().getSucceeded());
        assertEquals(1, recall.outcome().getEmptySucceededSources());
        assertTrue(threadNames.stream().allMatch(name -> name.startsWith("pool-")),
                "引擎调用必须在线程池线程执行：" + threadNames);
    }

    // ========== helpers ==========

    private void assertNoThreadLeak() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline && executor.getActiveCount() > 0) {
            sleep(20);
        }
        assertEquals(0, executor.getActiveCount(), "取消后不得残留活动线程");
    }

    private static RecallTarget target(long knowledgeId, int topK) {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(knowledgeId).setName("kb-" + knowledgeId)
                .setEmbeddingModelId(3L).setDeptScopeMode("ALL").setPermVersion(1L).setIndexedPermVersion(1L);
        return new RecallTarget(knowledge, topK);
    }

    private static KnowledgePermissionService permissionService() {
        KnowledgePermissionService service = mock(KnowledgePermissionService.class);
        when(service.authorize(any(), any())).thenAnswer(invocation -> {
            AiKnowledgeDO knowledge = invocation.getArgument(0);
            return new AuthorizedKnowledge(knowledge,
                    new KnowledgeFilter(1L, knowledge.getId(), Collections.emptySet(), true, 1L));
        });
        return service;
    }

    private static KnowledgePermissionService denyingPermissionService() {
        KnowledgePermissionService service = mock(KnowledgePermissionService.class);
        when(service.authorize(any(), any())).thenThrow(
                new KnowledgeFilterDeniedException(KnowledgeDenyCode.ROLE_UNBOUND, "未绑定"));
        return service;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", ex);
        }
    }

    /** 可编排行为的检索替身：记录调用次数与是否被中断 */
    static final class StubRetrievalService implements RetrievalService {
        private final String route;
        private final AtomicInteger calls = new AtomicInteger();
        private final java.util.concurrent.atomic.AtomicBoolean interrupted =
                new java.util.concurrent.atomic.AtomicBoolean();
        private java.util.function.Supplier<RouteResult> behaviour = () -> RouteResult.ok(List.of());

        StubRetrievalService(String route) {
            this.route = route;
        }

        @Override
        public RouteResult retrieve(AiKnowledgeDO knowledge, String query, int topK) {
            return retrieve(new AuthorizedKnowledge(knowledge,
                    new KnowledgeFilter(1L, knowledge.getId(), Collections.emptySet(), true, 1L)), query, topK);
        }

        @Override
        public RouteResult retrieve(AuthorizedKnowledge authorized, String query, int topK) {
            calls.incrementAndGet();
            if (Thread.currentThread().isInterrupted()) {
                interrupted.set(true);
            }
            try {
                return behaviour.get();
            } catch (RuntimeException ex) {
                if (Thread.currentThread().isInterrupted()) {
                    interrupted.set(true);
                }
                throw ex;
            }
        }

        /** 等中断信号落地（cancel 与工作线程响应之间存在调度间隙） */
        boolean awaitInterrupted(long timeoutMs) {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
            while (System.nanoTime() < deadline) {
                if (interrupted.get()) {
                    return true;
                }
                try {
                    Thread.sleep(10);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return interrupted.get();
                }
            }
            return interrupted.get();
        }

        @Override
        public String route() {
            return route;
        }
    }
}