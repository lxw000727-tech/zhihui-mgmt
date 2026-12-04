package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.framework.retrieval.KnowledgeRetrievalExecutorConfiguration;
import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalBudgetProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgePermissionService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 多库双路召回编排器：候选库 → 逐库授权（请求线程）→ 有界线程池并发双路检索（双层超时）→
 * 逐笔带回结果与请求级三态账本。
 *
 * <h2>超时语义</h2>
 * <ul>
 *   <li>外层：每路 {@code min(perKnowledgeMs, 剩余总 deadline)}，总 deadline 用单调时钟 {@code nanoTime}；</li>
 *   <li>内层：引擎客户端自身连接/读取超时（见 {@link RetrievalBudgetProperties}），恒小于外层；</li>
 *   <li>超时：{@code future.cancel(true)} 中断工作线程；若调用线程被中断，<b>恢复中断位</b>后继续收尾；</li>
 *   <li>deadline 后<b>未提交</b>的路不再调用，直接记 {@code RETRIEVAL_TIMEOUT}；已提交未取到结果的同样按超时记；</li>
 *   <li>排除项（权限/版本）在提交前短路，<b>永不</b>计入超时与失败。</li>
 * </ul>
 *
 * <h2>线程上下文</h2>
 * 工作线程不携带登录态；任务体内用 {@link TenantUtils#execute(Long, java.util.concurrent.Callable)}
 * 显式切租户，保证 MySQL 租户拦截器与显式 tenant_id 条件一致；结束即恢复，避免线程复用时串租户。
 *
 * <p>本方法为请求线程唯一入口，账本 {@link RetrievalOutcome} 只被请求线程写，无需加锁。
 */
@Slf4j
@Service
public class KnowledgeRecallOrchestrator {

    @Resource
    @lombok.Setter
    private KnowledgePermissionService knowledgePermissionService;
    @Resource
    @lombok.Setter
    private RetrievalBudgetProperties budgetProperties;
    @Resource
    @Qualifier(KnowledgeRetrievalExecutorConfiguration.EXECUTOR_BEAN_NAME)
    @lombok.Setter
    private ThreadPoolExecutor retrievalExecutor;
    /** 按 bean 名注入：字段名即 bean 名（存在两个 RetrievalService 实现） */
    @Resource
    @lombok.Setter
    private RetrievalService vectorRetrievalService;
    @Resource
    @lombok.Setter
    private RetrievalService keywordRetrievalService;

    public DualRouteRecall recall(List<RecallTarget> targets, String query, String mode) {
        RetrievalOutcome outcome = new RetrievalOutcome();
        // 1. 授权在请求线程完成：排除项在此短路，引擎调用不再查库
        Map<Long, AuthorizedKnowledge> authorized = new LinkedHashMap<>();
        for (RecallTarget target : targets) {
            AuthorizedKnowledge credential = authorize(target.knowledge(), outcome);
            if (credential != null) {
                authorized.put(target.knowledge().getId(), credential);
            }
        }

        // 2. 组装待执行的路（每库每路一个任务）
        List<RouteTask> tasks = new ArrayList<>();
        for (RecallTarget target : targets) {
            AuthorizedKnowledge credential = authorized.get(target.knowledge().getId());
            if (credential == null) {
                continue;
            }
            String traceId = cn.iocoder.yudao.module.ai.framework.audit.AuditTraceContext.current();
            if (target.vectorEnabled(mode)) {
                tasks.add(new RouteTask(target, credential, RouteKind.VECTOR, traceId));
            }
            if (target.keywordEnabled(mode)) {
                tasks.add(new RouteTask(target, credential, RouteKind.KEYWORD, traceId));
            }
        }

        // 3. 并发执行 + 预算
        Map<Long, RouteResult> vectorResults = new LinkedHashMap<>();
        Map<Long, RouteResult> keywordResults = new LinkedHashMap<>();
        executeWithBudget(tasks, query, outcome, vectorResults, keywordResults);

        // 4. 组装每库两路结果（被排除的库不在其中）
        Map<Long, KnowledgeRoutes> routes = new LinkedHashMap<>();
        for (RecallTarget target : targets) {
            if (!authorized.containsKey(target.knowledge().getId())) {
                continue;
            }
            routes.put(target.knowledge().getId(), new KnowledgeRoutes(
                    vectorResults.get(target.knowledge().getId()),
                    keywordResults.get(target.knowledge().getId())));
        }
        return new DualRouteRecall(routes, outcome);
    }

    private void executeWithBudget(List<RouteTask> tasks, String query, RetrievalOutcome outcome,
                                   Map<Long, RouteResult> vectorResults, Map<Long, RouteResult> keywordResults) {
        long deadline = System.nanoTime() + budgetProperties.totalNanos();
        int poolSize = Math.max(1, budgetProperties.getPoolSize());
        Map<RouteTask, Future<RouteResult>> inFlight = new LinkedHashMap<>();
        int next = 0;
        boolean aborted = false;

        // 3.1 预填：最多 poolSize 个在飞任务；deadline 已过则一个都不再提交
        while (!aborted && next < tasks.size() && inFlight.size() < poolSize) {
            next = submit(tasks, next, inFlight, query, outcome, deadline);
            if (next < 0) {
                aborted = true;
                next = -next; // 被拒绝的任务已记账，继续下一个
            }
        }

        // 3.2 逐个取结果：预算 = min(单路预算, 剩余总 deadline)；取完一个补一个
        while (!inFlight.isEmpty()) {
            Map.Entry<RouteTask, Future<RouteResult>> entry = inFlight.entrySet().iterator().next();
            RouteTask task = entry.getKey();
            Future<RouteResult> future = entry.getValue();
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0 || aborted) {
                future.cancel(true);
                outcome.recordTimeout(task.route(), task.knowledgeId(), "deadline reached before completion");
                inFlight.remove(task);
                aborted = true;
                continue;
            }
            long budget = Math.min(budgetProperties.perKnowledgeNanos(), remaining);
            try {
                RouteResult result = future.get(budget, TimeUnit.NANOSECONDS);
                store(result, task, vectorResults, keywordResults);
                outcome.record(result, task.route(), task.knowledgeId());
            } catch (TimeoutException ex) {
                // 在飞结果忽略：取消并中断工作线程
                future.cancel(true);
                outcome.recordTimeout(task.route(), task.knowledgeId(), "future budget exhausted");
            } catch (InterruptedException ex) {
                // 恢复中断位后继续收尾，避免把中断吞掉
                Thread.currentThread().interrupt();
                future.cancel(true);
                outcome.recordTimeout(task.route(), task.knowledgeId(), "caller interrupted");
                aborted = true;
            } catch (ExecutionException ex) {
                Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                // 取消导致的中断异常（工作线程被 cancel(true) 打断）统一按超时记账，不落 unknown
                if (future.isCancelled() || cause instanceof InterruptedException) {
                    outcome.recordTimeout(task.route(), task.knowledgeId(), "cancelled mid-flight");
                    inFlight.remove(task);
                    continue;
                }
                // 任务内未分类异常：按 unknown infra 记账（不落否定码），避免整请求 500
                Classification classification = RetrievalExceptionClassifier.classifyDetailed(cause);
                if (classification == null) {
                    outcome.record(RouteResult.infraFailed(RetrievalInfraCode.INFRA_UNAVAILABLE,
                            InfraCause.UNKNOWN, "unclassified: " + cause), task.route(), task.knowledgeId());
                } else {
                    outcome.record(RouteResult.infraFailed(classification.code(), classification.cause(),
                            String.valueOf(cause)), task.route(), task.knowledgeId());
                }
            } catch (java.util.concurrent.CancellationException ex) {
                outcome.recordTimeout(task.route(), task.knowledgeId(), "cancelled");
            }
            inFlight.remove(task);

            // 补位：deadline 之后不再提交，剩余任务在循环外统一记超时
            if (!aborted && next < tasks.size() && System.nanoTime() - deadline < 0) {
                next = submit(tasks, next, inFlight, query, outcome, deadline);
                if (next < 0) {
                    aborted = true;
                    next = -next;
                }
            }
        }

        // 3.3 deadline 后未启动的路：不再调用引擎，按超时记账
        while (next < tasks.size()) {
            RouteTask task = tasks.get(next++);
            outcome.recordTimeout(task.route(), task.knowledgeId(), "deadline reached before submit");
        }
    }

    /**
     * 提交一个任务。
     *
     * @return 下一个待提交下标；返回负数表示本次提交被拒绝（已计 OVERLOADED），绝对值仍为下一个下标
     */
    private int submit(List<RouteTask> tasks, int index, Map<RouteTask, Future<RouteResult>> inFlight, String query,
                       RetrievalOutcome outcome, long deadline) {
        RouteTask task = tasks.get(index);
        int next = index + 1;
        if (System.nanoTime() - deadline >= 0) {
            outcome.recordTimeout(task.route(), task.knowledgeId(), "deadline reached before submit");
            return -next;
        }
        try {
            inFlight.put(task, retrievalExecutor.submit(() -> runTask(task, query)));
            return next;
        } catch (RejectedExecutionException ex) {
            // AbortPolicy：池满快速失败，计 OVERLOADED（可重试），不排队
            outcome.recordOverloaded(task.route(), task.knowledgeId());
            return -next;
        }
    }

    private static void store(RouteResult result, RouteTask task, Map<Long, RouteResult> vectorResults,
                              Map<Long, RouteResult> keywordResults) {
        if (task.kind() == RouteKind.VECTOR) {
            vectorResults.put(task.knowledgeId(), result);
        } else {
            keywordResults.put(task.knowledgeId(), result);
        }
    }

    /**
     * 工作线程入口：先清掉陈旧中断位。
     *
     * 池线程在前一个任务被 {@code cancel(true)} 中断后会带着中断位复活；若不清理，下一个任务会
     * 一进来就被打断（真实引擎的 sleep/IO 会立即抛 InterruptedException），表现为“无故失败”。
     * 取消语义只针对被取消的那一个任务，中断位不得跨任务传播。
     */
    private RouteResult runTask(RouteTask task, String query) {
        Thread.interrupted(); // clear stale interrupt flag at task boundary
        try {
            // 显式透传 trace 到工作线程，结束恢复；避免线程复用时审计/日志串号
            return cn.iocoder.yudao.module.ai.framework.audit.AuditTraceContext.propagate(task.traceId(),
                    () -> TenantUtils.execute(task.tenantId(), () -> invoke(task, query)));
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("检索任务执行失败", ex);
        }
    }

    private RouteResult invoke(RouteTask task, String query) {
        RetrievalService service = task.kind() == RouteKind.VECTOR ? vectorRetrievalService : keywordRetrievalService;
        return service.retrieve(task.authorized(), query, task.candidateK());
    }

    private AuthorizedKnowledge authorize(AiKnowledgeDO knowledge, RetrievalOutcome outcome) {
        try {
            LoginUser loginUser = SecurityFrameworkUtils.getLoginUser();
            return knowledgePermissionService.authorize(knowledge, loginUser);
        } catch (KnowledgeFilterDeniedException ex) {
            // 业务否定（不存在/未绑定/无部门/版本未索引完成）：短路，零引擎调用
            outcome.recordExcluded(RetrievalOutcome.STAGE_PERMISSION, knowledge.getId(), ex.getReasonCode());
            return null;
        } catch (cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterInvariantException ex) {
            // 不变量（如并发修改）：记账后立刻 fail-closed 上抛——不可自动重试，由上层显式重读
            outcome.recordInvariantFailure(ex.getInvariantCode(), RetrievalOutcome.STAGE_PERMISSION,
                    knowledge.getId());
            throw ex;
        } catch (RuntimeException ex) {
            Classification classification = AbstractRetrievalService.classifyPermissionFailure(ex);
            if (classification == null) {
                throw ex; // 配置 / 未知异常：不落否定码
            }
            outcome.recordPermissionFailure(classification, knowledge.getId(), ex.toString());
            return null;
        }
    }

    enum RouteKind { VECTOR, KEYWORD }

    /** 一路任务：库 + 凭证 + 路线 */
    record RouteTask(RecallTarget target, AuthorizedKnowledge authorized, RouteKind kind, String traceId) {
        Long knowledgeId() {
            return target.knowledge().getId();
        }

        Long tenantId() {
            return authorized.filter().getTenantId();
        }

        int candidateK() {
            return target.topK();
        }

        String route() {
            return kind.name();
        }
    }
}