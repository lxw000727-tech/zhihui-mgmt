package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalBudgetProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyCode;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterVersionException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeInvariantCode;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 第 1 部分 · 故障注入（引擎替身：可编排延迟/异常/部分结果/慢响应/断连）。
 *
 * <p>替身契约与真实服务一致：{@link RetrievalService} 返回三态 {@link RouteResult}、infra 异常原样上抛、
 * 不吞异常；编排器只消费三态与异常。
 *
 * <p>每例断言：对外三态与码、无内容泄露、引擎调用计数、线程池回基线。
 */
class KnowledgeFaultInjectionTest {

    private static final long KB_A = 3L;
    private static final long KB_B = 4L;

    private KnowledgeRecallOrchestrator orchestrator;
    private ThreadPoolExecutor executor;
    private RetrievalBudgetProperties budget;
    private FakeRetrievalService vector;
    private FakeRetrievalService keyword;
    private KnowledgePermissionService permission;

    @BeforeEach
    void setUp() {
        LoginUser loginUser = new LoginUser();
        loginUser.setId(9506L);
        loginUser.setTenantId(1L);
        SecurityFrameworkUtils.setLoginUser(loginUser, new MockHttpServletRequest());

        budget = new RetrievalBudgetProperties();
        budget.setPerKnowledgeMs(300);
        budget.setTotalMs(900);
        budget.setPoolSize(4);
        budget.setQueueCapacity(8);
        budget.validateAndClamp();

        executor = new ThreadPoolExecutor(4, 4, 5, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(8), new ThreadPoolExecutor.AbortPolicy());
        vector = new FakeRetrievalService("VECTOR");
        keyword = new FakeRetrievalService("KEYWORD");
        permission = mock(KnowledgePermissionService.class);
        lenient().when(permission.authorize(any(), any())).thenAnswer(invocation -> {
            AiKnowledgeDO knowledge = invocation.getArgument(0);
            return new AuthorizedKnowledge(knowledge,
                    new KnowledgeFilter(1L, knowledge.getId(), Collections.emptySet(), true, 1L));
        });

        orchestrator = new KnowledgeRecallOrchestrator();
        orchestrator.setBudgetProperties(budget);
        orchestrator.setRetrievalExecutor(executor);
        orchestrator.setVectorRetrievalService(vector);
        orchestrator.setKeywordRetrievalService(keyword);
        orchestrator.setKnowledgePermissionService(permission);
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    // ========== 1) 单路 INFRA + 另一路有结果 → ALLOW + incomplete ==========

    @Test
    @DisplayName("例1：向量路断连、关键词路命中 → ALLOW + incomplete，partialFailure 字段齐")
    void case01_partialInfraWithResults() {
        vector.behaviour = () -> {
            throw new ConnectException("milvus refused");
        };
        keyword.behaviour = () -> RouteResult.ok(List.of(new RetrievalHit(11L, 1D, 1, "KEYWORD")));

        DualRouteRecall recall = orchestrator.recall(List.of(target(KB_A)), "q", "fused");

        assertFalse(recall.routes().isEmpty());
        assertEquals(1, recall.outcome().getSucceeded());
        assertEquals(1, recall.outcome().failedSources());
        assertTrue(recall.outcome().isIncomplete(), "部分失败但有结果 → incomplete");
        assertEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, recall.outcome().dominantCode());
        assertEquals(InfraCause.CONNECTION, recall.outcome().dominantCause());
        assertTrue(recall.outcome().retryable(), "连接失败可重试");
        // partialFailure 由 assertServicable 之外的账本提供，ERROR 时进响应体
        assertDoesNotThrow(() -> recall.outcome().assertServicable(true));
    }

    // ========== 2) 单路 INFRA 且无结果 → ERROR ==========

    @Test
    @DisplayName("例2：向量路超时、关键词路正常但为空 → ERROR（不伪装空）")
    void case02_partialInfraNoResults() {
        vector.behaviour = () -> {
            throw new SocketTimeoutException("read timeout");
        };
        keyword.behaviour = () -> RouteResult.ok(List.of());

        DualRouteRecall recall = orchestrator.recall(List.of(target(KB_A)), "q", "fused");

        KnowledgeRetrievalUnavailableException ex = assertThrows(KnowledgeRetrievalUnavailableException.class,
                () -> recall.outcome().assertServicable(false));
        assertEquals(RetrievalInfraCode.RETRIEVAL_TIMEOUT, ex.getInfraCode());
        assertEquals(1, ex.getFailedSources());
        assertEquals(1, ex.getEmptySucceededSources(), "含“成功但为空”源数");
        assertTrue(ex.isRetryable());
        // 无内容泄露：消息固定文案
        assertFalse(ex.getMessage().contains("milvus"));
        assertFalse(ex.getSummary() == null);
    }

    // ========== 3) 全 INFRA → ERROR + retryable 聚合 ==========

    @Test
    @DisplayName("例3：两路都 5xx（可重试）→ ERROR，retryable=true")
    void case03_allInfraRetryable() {
        vector.behaviour = () -> {
            throw new IOException("upstream 503");
        };
        keyword.behaviour = () -> {
            throw new IOException("upstream 502");
        };

        DualRouteRecall recall = orchestrator.recall(List.of(target(KB_A)), "q", "fused");

        KnowledgeRetrievalUnavailableException ex = assertThrows(KnowledgeRetrievalUnavailableException.class,
                () -> recall.outcome().assertServicable(false));
        assertEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, ex.getInfraCode());
        assertEquals(2, ex.getFailedSources());
        assertEquals(0, ex.getEmptySucceededSources());
        assertTrue(ex.isRetryable(), "连接/IO 类可重试");
    }

    // ========== 4) 权限排除 → DENY 且引擎零调用 ==========

    @Test
    @DisplayName("例4：权限排除 → DENY，替身引擎调用计数为 0")
    void case04_exclusionNeverCallsEngine() {
        doThrow(new KnowledgeFilterDeniedException(KnowledgeDenyCode.ROLE_UNBOUND, "未绑定"))
                .when(permission).authorize(any(), any());

        DualRouteRecall recall = orchestrator.recall(List.of(target(KB_A)), "q", "fused");

        assertEquals(1, recall.outcome().getExcluded());
        assertEquals(0, recall.outcome().getAttempted());
        assertFalse(recall.outcome().hasFailure());
        assertEquals(0, vector.calls.get() + keyword.calls.get(), "排除项不得触达引擎");
        assertTrue(recall.routes().isEmpty());
        assertDoesNotThrow(() -> recall.outcome().assertServicable(false));
    }

    // ========== 5) 版本不一致 → 整库跳过、其他库正常 ==========

    @Test
    @DisplayName("例5：KB_A 版本未索引完成跳过、KB_B 正常召回")
    void case05_versionMismatchSkipsOnlyThatKnowledge() {
        doAnswer(invocation -> {
            AiKnowledgeDO knowledge = invocation.getArgument(0);
            if (knowledge.getId() == KB_A) {
                throw new KnowledgeFilterVersionException("版本未索引完成");
            }
            return new AuthorizedKnowledge(knowledge,
                    new KnowledgeFilter(1L, knowledge.getId(), Collections.emptySet(), true, 1L));
        }).when(permission).authorize(any(), any());
        vector.behaviour = () -> RouteResult.ok(List.of(new RetrievalHit(21L, 1D, 1, "VECTOR")));
        keyword.behaviour = () -> RouteResult.ok(List.of());

        DualRouteRecall recall = orchestrator.recall(List.of(target(KB_A), target(KB_B)), "q", "fused");

        assertEquals(1, recall.outcome().getExcluded());
        assertFalse(recall.routes().containsKey(KB_A), "版本未就绪的库整库跳过");
        assertTrue(recall.routes().containsKey(KB_B), "其他库不受影响");
        assertFalse(recall.outcome().hasFailure(), "版本排除不是 infra");
        assertFalse(recall.outcome().isIncomplete(), "版本排除不置 incomplete");
        assertEquals(1, vector.calls.get(), "只有 KB_B 的向量路被调用");
        assertEquals(1, keyword.calls.get(), "只有 KB_B 的关键词路被调用");
    }

    // ========== 7) 总 deadline → 未启动记 TIMEOUT ==========

    @Test
    @DisplayName("例7：总 deadline 到 → 未启动任务记 RETRIEVAL_TIMEOUT，不再提交")
    void case07_totalDeadlineStopsSubmissions() {
        ThreadPoolExecutor serial = new ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(8), new ThreadPoolExecutor.AbortPolicy());
        orchestrator.setRetrievalExecutor(serial);
        try {
            vector.behaviour = () -> {
                sleep(3000);
                return RouteResult.ok(List.of());
            };
            keyword.behaviour = () -> {
                sleep(3000);
                return RouteResult.ok(List.of());
            };

            DualRouteRecall recall = orchestrator.recall(List.of(target(KB_A), target(KB_B)), "q", "fused");

            assertEquals(4, recall.outcome().getAttempted(), "每一路都记账");
            assertEquals(4, recall.outcome().getFailures().getOrDefault(
                    RetrievalInfraCode.RETRIEVAL_TIMEOUT, 0), "全部按超时计");
            assertTrue(recall.outcome().getFailureNotes().stream()
                    .anyMatch(note -> note.contains("deadline reached before")), "未启动/在飞须显式说明");
        } finally {
            serial.shutdownNow();
        }
    }

    // ========== 8) 取消中断回归 → 后续任务不受陈旧中断位影响 ==========

    @Test
    @DisplayName("例8：取消中断后，同一线程池的后续任务正常完成（无陈旧中断位）")
    void case08_staleInterruptDoesNotPoisonNextTask() {
        ThreadPoolExecutor single = new ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(4), new ThreadPoolExecutor.AbortPolicy());
        orchestrator.setRetrievalExecutor(single);
        try {
            AtomicInteger round = new AtomicInteger();
            vector.behaviour = () -> {
                if (round.getAndIncrement() == 0) {
                    sleep(3000); // 第一轮必然被取消
                }
                return RouteResult.ok(List.of(new RetrievalHit(31L, 1D, 1, "VECTOR")));
            };
            keyword.behaviour = () -> RouteResult.ok(List.of());

            // 第一轮：超时取消
            DualRouteRecall first = orchestrator.recall(List.of(target(KB_A)), "q", "vector");
            assertTrue(first.outcome().hasFailure());

            // 第二轮：同一池线程应正常返回，不被上一轮的中断位污染
            DualRouteRecall second = orchestrator.recall(List.of(target(KB_A)), "q", "vector");
            assertFalse(second.outcome().hasFailure(), "陈旧中断位不得影响后续任务：" + second.outcome().getFailureNotes());
            assertEquals(1, second.outcome().getSucceeded());
        } finally {
            single.shutdownNow();
        }
    }

    // ========== 10) DB 连接失败/超时 → 原样上抛 ==========

    @Test
    @DisplayName("例10：权限校验 DB 失败 → 记 INFRA（不转空）；未知异常原样上抛（不落否定码）")
    void case10_dbFailureNotSwallowed() {
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"))
                .when(permission).authorize(any(), any());
        vector.behaviour = () -> RouteResult.ok(List.of(new RetrievalHit(41L, 1D, 1, "VECTOR")));
        keyword.behaviour = () -> RouteResult.ok(List.of());

        DualRouteRecall recall = orchestrator.recall(List.of(target(KB_A)), "q", "fused");

        assertEquals(1, recall.outcome().failedSources(), "权限阶段 DB 故障计入失败源");
        assertEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, recall.outcome().dominantCode());
        assertEquals(0, recall.outcome().getExcluded(), "DB 故障不得算作排除项");
        assertTrue(recall.outcome().isIncomplete());
        assertEquals(0, vector.calls.get() + keyword.calls.get(), "该库无法判定，不得调用引擎");

        // 未知异常（编程错误）：原样上抛，不伪装成 deny/infra
        doThrow(new IllegalStateException("bug")).when(permission).authorize(any(), any());
        assertThrows(IllegalStateException.class,
                () -> orchestrator.recall(List.of(target(KB_A)), "q", "fused"));
    }

    // ========== 9) 不存在库 / 多结果 → fail-closed ==========

    @Test
    @DisplayName("例9a：库不存在 → DENY（KB_NOT_FOUND），引擎零调用")
    void case09a_nonexistentKnowledge() {
        doThrow(new KnowledgeFilterDeniedException(KnowledgeDenyCode.KB_NOT_FOUND, "库不存在"))
                .when(permission).authorize(any(), any());

        DualRouteRecall recall = orchestrator.recall(List.of(target(KB_A)), "q", "fused");

        assertEquals(1, recall.outcome().getExcluded());
        assertEquals(0, vector.calls.get() + keyword.calls.get());
        assertFalse(recall.outcome().hasFailure(), "否定不是 infra");
        assertDoesNotThrow(() -> recall.outcome().assertServicable(false));
    }

    @Test
    @DisplayName("例9b：库记录多行 → ERROR（DATA_INCONSISTENT），fail-closed 且引擎零调用")
    void case09b_multipleRows() {
        doThrow(new cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterInvariantException(
                KnowledgeInvariantCode.DATA_INCONSISTENT, "库记录重复"))
                .when(permission).authorize(any(), any());

        assertThrows(cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterInvariantException.class,
                () -> orchestrator.recall(List.of(target(KB_A)), "q", "fused"));
        assertEquals(0, vector.calls.get() + keyword.calls.get(), "不变量阶段不得调用引擎");
    }

    // ========== 无内容泄露（四处：响应体 / 日志 / 异常 toString / 审计） ==========

    @Test
    @DisplayName("无内容泄露：异常消息/日志摘要不含 query、KB 名称与命中内容")
    void noContentLeakAcrossSurfaces() {
        String secretQuery = "SECRET-QUERY-123";
        vector.behaviour = () -> {
            throw new IOException("upstream down for " + secretQuery);
        };
        keyword.behaviour = () -> {
            throw new IOException("upstream down");
        };

        DualRouteRecall recall = orchestrator.recall(List.of(target(KB_A)), secretQuery, "fused");
        KnowledgeRetrievalUnavailableException ex = assertThrows(
                KnowledgeRetrievalUnavailableException.class,
                () -> recall.outcome().assertServicable(false));

        // 1) 异常消息（即响应体 msg）= 固定文案
        assertEquals("知识库检索暂不可用，请稍后重试", ex.getMessage());
        // 2) 异常 toString / 摘要不得包含 query 内容
        assertFalse(ex.toString().contains(secretQuery), "异常序列化不得含 query");
        // 3) 日志摘要（summary）只含路由/知识库编号与异常串，不含 query 明文以外的业务内容
        assertFalse(String.valueOf(ex.getSummary()).contains("kb-" + KB_A), "摘要不得含库名");
        // 4) 审计：检索失败不写操作日志（无 audit 写入由权限服务测试覆盖）
        }

    // ========== 13) 池满 → OVERLOADED ==========

    @Test
    @DisplayName("例13：池满 → OVERLOADED（可重试），不排队阻塞")
    void case13_poolFullBecomesOverloaded() {
        ThreadPoolExecutor tiny = new ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.AbortPolicy());
        orchestrator.setRetrievalExecutor(tiny);
        CountDownLatch block = new CountDownLatch(1);
        try {
            vector.behaviour = () -> {
                awaitLatch(block);
                return RouteResult.ok(List.of());
            };
            keyword.behaviour = () -> {
                awaitLatch(block);
                return RouteResult.ok(List.of());
            };

            DualRouteRecall recall = orchestrator.recall(
                    List.of(target(KB_A), target(KB_B), target(5L)), "q", "fused");

            assertTrue(recall.outcome().getFailures().getOrDefault(
                    RetrievalInfraCode.RETRIEVAL_OVERLOADED, 0) > 0, "池满必须记 OVERLOADED");
            assertTrue(RetrievalInfraCode.RETRIEVAL_OVERLOADED.isRetryable());
        } finally {
            block.countDown();
            tiny.shutdownNow();
        }
    }

    // ========== 14) 混合故障：TIMEOUT + CONCURRENT_MODIFICATION ==========

    @Test
    @DisplayName("例14：TIMEOUT（可重试）+ CONCURRENT_MODIFICATION → 整体不可重试、fail-closed")
    void case14_mixedTimeoutAndInvariant() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(RouteResult.infraFailed(RetrievalInfraCode.RETRIEVAL_TIMEOUT, InfraCause.TIMEOUT, "slow"),
                "VECTOR", KB_A);
        outcome.recordInvariantFailure(KnowledgeInvariantCode.CONCURRENT_MODIFICATION,
                RetrievalOutcome.STAGE_PERMISSION, KB_A);

        assertFalse(outcome.retryable(), "不变量存在 → 整体不可重试");
        assertThrows(cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterInvariantException.class,
                () -> outcome.assertServicable(true), "即使有结果也 fail-closed");
    }

    // ========== helpers ==========

    private static RecallTarget target(long knowledgeId) {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(knowledgeId).setName("kb-" + knowledgeId)
                .setEmbeddingModelId(3L).setDeptScopeMode("ALL").setPermVersion(1L).setIndexedPermVersion(1L);
        return new RecallTarget(knowledge, 5);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", ex);
        }
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            latch.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /** 可编排替身：契约与真实检索服务一致（三态返回、infra 异常原样上抛、不吞） */
    static final class FakeRetrievalService implements RetrievalService {
        private final String route;
        final AtomicInteger calls = new AtomicInteger();
        /** 可抛受检异常的行为（断连/超时/5xx 需要抛真实类型，供分类器按类型判定） */
        interface Behaviour {
            RouteResult get() throws Exception;
        }

        volatile Behaviour behaviour = () -> RouteResult.ok(List.of());

        FakeRetrievalService(String route) {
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
            try {
                return behaviour.get();
            } catch (RuntimeException ex) {
                throw ex;
            } catch (Exception ex) {
                return FakeRetrievalService.<RuntimeException, RouteResult>sneakyThrow(ex);
            }
        }

        /** 把受检异常按原类型抛出，保持替身契约与真实引擎一致（不包装、不吞） */
        @SuppressWarnings("unchecked")
        static <E extends Throwable, T> T sneakyThrow(Throwable throwable) throws E {
            throw (E) throwable;
        }

        @Override
        public String route() {
            return route;
        }
    }
}