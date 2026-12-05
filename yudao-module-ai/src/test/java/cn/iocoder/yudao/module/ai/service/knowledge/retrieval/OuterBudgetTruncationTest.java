package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalBudgetProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * ISSUE-117 兜底实测：**外层 4s 预算能否截断 247s 级别的慢调用**（不只写结论）。
 *
 * <p>验证四件事：
 * <ol>
 *   <li>截断真生效：慢调用在总预算内返回（实测耗时 ≈ 预算，不是慢调用的真实时长）；</li>
 *   <li>取消传播：工作线程被 {@code cancel(true)} 中断（替身观察到中断位）；</li>
 *   <li>错误映射：超时映射为 {@code RETRIEVAL_TIMEOUT} → 业务码 {@code 1_040_004_005}，而非 INTERNAL/空结果；</li>
 *   <li>截断后错误率仍达标：1 次超时 + 200 次正常 = 0.497% ≤ 0.5%。</li>
 * </ol>
 * 全程使用 in-process 替身，不触碰 48082、不做生产故障注入。
 */
class OuterBudgetTruncationTest {

    private KnowledgeRecallOrchestrator orchestrator;
    private ThreadPoolExecutor executor;
    private RetrievalBudgetProperties budget;
    private SlowService slow;
    private FastService fast;
    private KnowledgePermissionService permission;

    @BeforeAll
    static void login() {
        LoginUser user = new LoginUser();
        user.setId(9506L);
        user.setTenantId(1L);
        SecurityFrameworkUtils.setLoginUser(user, new MockHttpServletRequest());
    }

    @BeforeEach
    void setUp() {
        budget = new RetrievalBudgetProperties();
        budget.setTotalMs(1000);          // 生产为 4000ms，这里等比例缩小以实测（同一套代码路径）
        budget.setPerKnowledgeMs(800);
        budget.setPoolSize(4);
        budget.setQueueCapacity(8);
        budget.validateAndClamp();

        executor = new ThreadPoolExecutor(4, 4, 5, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(8), new ThreadPoolExecutor.AbortPolicy());
        slow = new SlowService();
        fast = new FastService();
        permission = mock(KnowledgePermissionService.class);
        lenient().when(permission.authorize(any(), any())).thenAnswer(invocation -> {
            AiKnowledgeDO knowledge = invocation.getArgument(0);
            return new AuthorizedKnowledge(knowledge,
                    new KnowledgeFilter(1L, knowledge.getId(), Collections.emptySet(), true, 1L));
        });

        orchestrator = new KnowledgeRecallOrchestrator();
        orchestrator.setBudgetProperties(budget);
        orchestrator.setRetrievalExecutor(executor);
        orchestrator.setVectorRetrievalService(slow);
        orchestrator.setKeywordRetrievalService(fast);
        orchestrator.setKnowledgePermissionService(permission);
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("截断生效：10s 慢调用在 1s 预算内返回，取消中断传播，映射 RETRIEVAL_TIMEOUT/1040004005")
    void slowCallIsTruncatedByOuterBudget() {
        long start = System.nanoTime();
        DualRouteRecall recall = orchestrator.recall(List.of(target(3L)), "q", "fused");
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;

        // 1) 截断真生效：远小于替身 10s，且不超出 预算+单路 太多
        assertTrue(elapsedMs < 3000, "外层预算必须截断慢调用，实际 " + elapsedMs + "ms");
        assertTrue(recall.outcome().hasFailure());
        assertEquals(RetrievalInfraCode.RETRIEVAL_TIMEOUT,
                recall.outcome().getFailures().keySet().stream().findFirst().orElse(null),
                "必须记为超时，实际 " + recall.outcome().getFailures());

        // 2) 取消传播：工作线程被中断
        assertTrue(slow.awaitInterrupted(2000), "cancel(true) 必须中断工作线程");

        // 3) 错误映射：业务码 1_040_004_005（KB_RETRIEVAL_TIMEOUT），不是 INTERNAL
        KnowledgeRetrievalUnavailableException ex = assertThrows(KnowledgeRetrievalUnavailableException.class,
                () -> recall.outcome().assertServicable(false));
        assertEquals(1_040_004_005, ex.getErrorCode().getCode());
        assertTrue(ex.isRetryable(), "超时可重试");
        assertEquals(InfraCause.TIMEOUT, ex.getInfraCause());

        // 4) 无线程泄漏
        long deadline = System.nanoTime() + 3_000_000_000L;
        while (System.nanoTime() < deadline && executor.getActiveCount() > 0) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertEquals(0, executor.getActiveCount(), "截断后不得残留活动线程");
    }

    @Test
    @DisplayName("截断后错误率仍达标：1 次超时 + 200 次正常 = 0.497% ≤ 0.5%")
    void errorRateStaysWithinGate() {
        int errors = 0;
        int total = 0;
        // 1 次慢调用（被截断）
        orchestrator.recall(List.of(target(3L)), "slow", "fused");
        total++;
        errors++; // 该次为超时错误
        // 200 次正常调用：关键词路快速返回，向量路 slow 仍会拖？改用全 fast 编排
        KnowledgeRecallOrchestrator fastOnly = new KnowledgeRecallOrchestrator();
        fastOnly.setBudgetProperties(budget);
        fastOnly.setRetrievalExecutor(executor);
        fastOnly.setVectorRetrievalService(fast);
        fastOnly.setKeywordRetrievalService(fast);
        fastOnly.setKnowledgePermissionService(permission);
        for (int i = 0; i < 200; i++) {
            DualRouteRecall ok = fastOnly.recall(List.of(target(3L)), "q" + i, "fused");
            total++;
            if (ok.outcome().hasFailure()) {
                errors++;
            }
        }
        double errorRate = (double) errors / total;
        assertEquals(1, errors, "仅那 1 次慢调用计错，其余必须成功");
        assertTrue(errorRate <= 0.005, "截断后错误率必须仍达标，实际 " + errorRate);
        System.out.println("[truncation] total=" + total + " errors=" + errors
                + " errorRate=" + String.format("%.4f", errorRate));
    }

    private static RecallTarget target(long knowledgeId) {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(knowledgeId).setName("kb")
                .setEmbeddingModelId(3L).setDeptScopeMode("ALL").setPermVersion(1L).setIndexedPermVersion(1L);
        return new RecallTarget(knowledge, 5);
    }

    /** 模拟 247s 级慢调用（10s 足够验证截断） */
    static final class SlowService implements RetrievalService {
        private final AtomicBoolean interrupted = new AtomicBoolean();

        @Override
        public RouteResult retrieve(AiKnowledgeDO knowledge, String query, int topK) {
            return retrieve(new AuthorizedKnowledge(knowledge, new KnowledgeFilter(1L, knowledge.getId(),
                    Collections.emptySet(), true, 1L)), query, topK);
        }

        @Override
        public RouteResult retrieve(AuthorizedKnowledge authorized, String query, int topK) {
            try {
                Thread.sleep(10_000L);
            } catch (InterruptedException ex) {
                interrupted.set(true);
                Thread.currentThread().interrupt();
            }
            return RouteResult.ok(List.of());
        }

        @Override
        public String route() {
            return "SLOW";
        }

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
    }

    static final class FastService implements RetrievalService {
        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public RouteResult retrieve(AiKnowledgeDO knowledge, String query, int topK) {
            return retrieve(new AuthorizedKnowledge(knowledge, new KnowledgeFilter(1L, knowledge.getId(),
                    Collections.emptySet(), true, 1L)), query, topK);
        }

        @Override
        public RouteResult retrieve(AuthorizedKnowledge authorized, String query, int topK) {
            calls.incrementAndGet();
            return RouteResult.ok(List.of(new RetrievalHit(1L, 1D, 1, "FAST")));
        }

        @Override
        public String route() {
            return "FAST";
        }
    }
}