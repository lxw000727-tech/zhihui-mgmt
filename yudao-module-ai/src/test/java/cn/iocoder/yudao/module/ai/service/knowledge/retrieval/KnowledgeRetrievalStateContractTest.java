package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 三态裁决契约：ALLOW（含 incomplete）/ DENY / ERROR 的判定边界；排除项永不计入失败与超时；零副作用。
 */
class KnowledgeRetrievalStateContractTest {

    private static RouteResult ok(long... ids) {
        List<RetrievalHit> hits = new java.util.ArrayList<>();
        int rank = 1;
        for (long id : ids) {
            hits.add(new RetrievalHit(id, 1D / rank, rank++, "TEST"));
        }
        return RouteResult.ok(hits);
    }

    private static RouteResult emptyOk() {
        return RouteResult.ok(List.of());
    }

    private static RouteResult failed(RetrievalInfraCode code) {
        return RouteResult.infraFailed(code, "stub");
    }

    @Test
    @DisplayName("ALLOW：无失败有结果 → 不抛错、incomplete=false")
    void allowWithResults() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(ok(1L), "VECTOR", 3L);
        outcome.record(emptyOk(), "KEYWORD", 3L);

        assertDoesNotThrow(() -> outcome.assertServicable(true));
        assertFalse(outcome.isIncomplete());
        assertEquals(KnowledgeRetrievalState.ALLOW, state(outcome, true));
    }

    @Test
    @DisplayName("DENY：仅排除项 → 不抛错、incomplete=false、零引擎尝试")
    void denyWithExclusionsOnly() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.recordExcluded(RetrievalOutcome.STAGE_PERMISSION, 3L, KnowledgeDenyCode.ROLE_UNBOUND.code());
        outcome.recordExcluded(RetrievalOutcome.STAGE_PERMISSION, 4L, KnowledgeDenyCode.KB_NOT_FOUND.code());

        assertDoesNotThrow(() -> outcome.assertServicable(false));
        assertFalse(outcome.isIncomplete());
        assertEquals(2, outcome.getExcluded());
        assertEquals(0, outcome.getAttempted(), "排除项不得计入尝试");
        assertEquals(KnowledgeRetrievalState.DENY, state(outcome, false));
    }

    @Test
    @DisplayName("DENY：正常无命中（引擎成功但空）→ 不抛错、incomplete=false")
    void denyWithEmptyHits() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(emptyOk(), "VECTOR", 3L);
        outcome.record(emptyOk(), "KEYWORD", 3L);

        assertDoesNotThrow(() -> outcome.assertServicable(false));
        assertFalse(outcome.isIncomplete());
        assertEquals(KnowledgeRetrievalState.DENY, state(outcome, false));
    }

    @Test
    @DisplayName("ALLOW + incomplete：部分路 infra 失败但仍有结果")
    void allowIncompleteWhenPartialFailureWithResults() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(ok(11L), "VECTOR", 3L);
        outcome.record(failed(RetrievalInfraCode.RETRIEVAL_TIMEOUT), "KEYWORD", 3L);

        assertDoesNotThrow(() -> outcome.assertServicable(true));
        assertTrue(outcome.isIncomplete());
        assertEquals(RetrievalInfraCode.RETRIEVAL_TIMEOUT, outcome.dominantCode());
        assertEquals(KnowledgeRetrievalState.ALLOW, state(outcome, true));
    }

    @Test
    @DisplayName("ERROR：全候选 infra 失败 → 抛稳定错误码，不伪装空结果")
    void errorWhenAllFailed() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(failed(RetrievalInfraCode.INFRA_UNAVAILABLE), "VECTOR", 3L);
        outcome.record(failed(RetrievalInfraCode.INFRA_UNAVAILABLE), "KEYWORD", 3L);

        KnowledgeRetrievalUnavailableException ex = assertThrows(KnowledgeRetrievalUnavailableException.class,
                () -> outcome.assertServicable(false));
        assertEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, ex.getInfraCode());
        assertEquals(1_040_004_004, ex.getErrorCode().getCode());
        assertEquals(KnowledgeRetrievalState.ERROR, state(outcome, false));
    }

    @Test
    @DisplayName("契约①：1 故障 + 1 真空（成功但为空）→ ERROR，并带 partial_failure 明细")
    void contract_oneFailureOneTrulyEmpty_isError() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(emptyOk(), "VECTOR", 3L);
        outcome.record(failed(RetrievalInfraCode.ENGINE_RATE_LIMITED), "KEYWORD", 3L);

        KnowledgeRetrievalUnavailableException ex = assertThrows(KnowledgeRetrievalUnavailableException.class,
                () -> outcome.assertServicable(false));
        assertEquals(RetrievalInfraCode.ENGINE_RATE_LIMITED, ex.getInfraCode());
        assertEquals(1, ex.getFailedSources(), "失败源数");
        assertEquals(1, ex.getEmptySucceededSources(), "成功但为空的源数");
        assertEquals(InfraCause.RATE_LIMITED, ex.getInfraCause());
        assertTrue(ex.isRetryable(), "限流可重试");
        // 不能把“有源没查到”当成“确实无匹配”
        assertNotEquals(0, ex.getFailedSources());
    }

    @Test
    @DisplayName("契约②：1 故障 + 1 命中 → ALLOW + incomplete=true（不抛错）")
    void contract_oneFailureOneHit_isAllowIncomplete() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(ok(11L), "VECTOR", 3L);
        outcome.record(failed(RetrievalInfraCode.RETRIEVAL_TIMEOUT), "KEYWORD", 3L);

        assertDoesNotThrow(() -> outcome.assertServicable(true));
        assertTrue(outcome.isIncomplete());
        assertEquals(1, outcome.failedSources());
        assertEquals(0, outcome.emptySucceededSources());
        assertEquals(KnowledgeRetrievalState.ALLOW, state(outcome, true));
    }

    @Test
    @DisplayName("排除项与失败并存：排除不计失败，有结果 → ALLOW+incomplete")
    void exclusionsNeverCountAsFailure() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.recordExcluded(RetrievalOutcome.STAGE_PERMISSION, 4L, KnowledgeDenyCode.DEPT_NOT_IN_SCOPE.code());
        outcome.record(ok(11L), "VECTOR", 3L);
        outcome.record(failed(RetrievalInfraCode.ENGINE_BAD_RESPONSE), "KEYWORD", 3L);

        assertDoesNotThrow(() -> outcome.assertServicable(true));
        assertEquals(1, outcome.getExcluded());
        assertEquals(1, outcome.getSucceeded());
        assertEquals(1, outcome.getFailures().get(RetrievalInfraCode.ENGINE_BAD_RESPONSE));
        assertTrue(outcome.isIncomplete());
    }

    @Test
    @DisplayName("多类故障并存：对外只暴露一个码，不可重试优先（声明顺序）")
    void dominantCodePrefersNonRetryable() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(failed(RetrievalInfraCode.INFRA_UNAVAILABLE), "VECTOR", 3L);
        outcome.record(failed(RetrievalInfraCode.ENGINE_AUTH_FAILED), "KEYWORD", 3L);
        outcome.record(failed(RetrievalInfraCode.ENGINE_BAD_RESPONSE), "KEYWORD", 3L);

        assertEquals(RetrievalInfraCode.ENGINE_AUTH_FAILED, outcome.dominantCode());
        KnowledgeRetrievalUnavailableException ex = assertThrows(KnowledgeRetrievalUnavailableException.class,
                () -> outcome.assertServicable(false));
        assertEquals(KnowledgeRetrievalUnavailableException.class, ex.getClass());
    }

    @Test
    @DisplayName("权限校验阶段 infra 失败计入失败（该库无法判定，不算排除项）")
    void permissionStageFailureCountsAsInfra() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.recordPermissionFailure(RetrievalInfraCode.INFRA_UNAVAILABLE, 3L, "db down");

        assertEquals(1, outcome.getAttempted());
        assertEquals(0, outcome.getExcluded());
        assertThrows(KnowledgeRetrievalUnavailableException.class, () -> outcome.assertServicable(false));
    }

    @Test
    @DisplayName("ISSUE-110：原因 UNKNOWN 时 retryable=false（不承诺自动重试）")
    void unknownCauseIsNotRetryable() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(RouteResult.infraFailed(RetrievalInfraCode.INFRA_UNAVAILABLE, InfraCause.UNKNOWN, "milvus wrapped"),
                "VECTOR", 3L);

        KnowledgeRetrievalUnavailableException ex = assertThrows(KnowledgeRetrievalUnavailableException.class,
                () -> outcome.assertServicable(false));
        assertEquals(InfraCause.UNKNOWN, ex.getInfraCause());
        assertFalse(ex.isRetryable(), "UNKNOWN 原因不得标可重试");
        // 码本身默认可重试，但原因未知时对外必须降级为不可重试
        assertTrue(RetrievalInfraCode.INFRA_UNAVAILABLE.isRetryable());
    }

    @Test
    @DisplayName("P0：detail 里含 code=/cause= 子串也不得污染 dominantCause（只查类型化 Map）")
    void detailSubstringsDoNotAffectDominantCause() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        // 第一笔：TIMEOUT 码 + TIMEOUT 原因，但 detail 里伪装成 AUTH_FAILED/UNKNOWN
        outcome.record(RouteResult.infraFailed(RetrievalInfraCode.RETRIEVAL_TIMEOUT, InfraCause.TIMEOUT,
                "upstream said code=ENGINE_AUTH_FAILED cause=UNKNOWN"), "VECTOR", 3L);
        // 第二笔：INFRA_UNAVAILABLE + UNKNOWN
        outcome.record(RouteResult.infraFailed(RetrievalInfraCode.INFRA_UNAVAILABLE, InfraCause.UNKNOWN,
                "wrapped code=TIMEOUT cause=BAD_RESPONSE"), "KEYWORD", 3L);

        // 真实失败码是 TIMEOUT + INFRA_UNAVAILABLE；detail 里伪造的 AUTH_FAILED 不得进入判定
        assertEquals(RetrievalInfraCode.RETRIEVAL_TIMEOUT, outcome.dominantCode(),
                "dominantCode 只看真实码，不受 detail 文本影响");
        assertEquals(InfraCause.TIMEOUT, outcome.dominantCause(),
                "dominantCause 取自类型化 (code,cause) 键，不受 detail 文本影响");
        assertEquals(2, outcome.failureKeyCounts().size());
    }

    @Test
    @DisplayName("P0：retryable 按全量失败聚合（任一不可重试即不可重试），不由 dominantCause 推导")
    void retryableAggregatesAllFailures() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        // 多数可重试（2 笔 TIMEOUT），少量不可重试（1 笔 BAD_RESPONSE）→ 整体不可重试
        outcome.record(RouteResult.infraFailed(RetrievalInfraCode.RETRIEVAL_TIMEOUT, InfraCause.TIMEOUT, "a"), "V", 1L);
        outcome.record(RouteResult.infraFailed(RetrievalInfraCode.RETRIEVAL_TIMEOUT, InfraCause.TIMEOUT, "b"), "K", 1L);
        outcome.record(RouteResult.infraFailed(RetrievalInfraCode.ENGINE_BAD_RESPONSE, InfraCause.BAD_RESPONSE, "c"),
                "V", 2L);

        assertTrue(RetrievalInfraCode.RETRIEVAL_TIMEOUT.isRetryable());
        assertFalse(RetrievalInfraCode.ENGINE_BAD_RESPONSE.isRetryable());
        assertFalse(outcome.retryable(), "只要有一笔不可重试，整体就不可重试");
    }

    @Test
    @DisplayName("P0：全部可重试时才可重试（超时 + 限流）")
    void retryableOnlyWhenAllRetryable() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(RouteResult.infraFailed(RetrievalInfraCode.RETRIEVAL_TIMEOUT, InfraCause.TIMEOUT, "a"), "V", 1L);
        outcome.record(RouteResult.infraFailed(RetrievalInfraCode.ENGINE_RATE_LIMITED, InfraCause.RATE_LIMITED, "b"),
                "K", 1L);

        assertTrue(outcome.retryable());
    }

    @Test
    @DisplayName("P0：可重试失败 + CONCURRENT_MODIFICATION → 整体不可重试，且不变量进类型化 Map")
    void retryableInfraPlusInvariant_isNotRetryable() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(RouteResult.infraFailed(RetrievalInfraCode.RETRIEVAL_TIMEOUT, InfraCause.TIMEOUT, "slow"),
                "VECTOR", 3L);
        outcome.recordInvariantFailure(
                cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeInvariantCode.CONCURRENT_MODIFICATION,
                RetrievalOutcome.STAGE_PERMISSION, 3L);

        assertTrue(RetrievalInfraCode.RETRIEVAL_TIMEOUT.isRetryable(), "单独看 infra 失败是可重试的");
        assertFalse(outcome.retryable(), "存在不变量失败时整体不可自动重试");
        assertTrue(outcome.hasBlockingInvariant());
        assertEquals(2, outcome.failureKeyCounts().size(), "infra 键与 invariant 键分别计数");
        assertTrue(outcome.failureKeyCounts().keySet().stream()
                .anyMatch(key -> key instanceof RetrievalOutcome.InvariantKey), "不变量已进类型化 Map");
    }

    @Test
    @DisplayName("P0：有结果也不放行——不变量 fail-closed（assertServicable(true) 仍抛）")
    void invariantFailsClosedEvenWithResults() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(ok(11L), "VECTOR", 3L);
        outcome.recordInvariantFailure(
                cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeInvariantCode.CONCURRENT_MODIFICATION,
                RetrievalOutcome.STAGE_PERMISSION, 3L);

        cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterInvariantException ex =
                assertThrows(cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterInvariantException.class,
                        () -> outcome.assertServicable(true));
        assertEquals(cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeInvariantCode.CONCURRENT_MODIFICATION,
                ex.getInvariantCode());
        // 内部码名不得出现在异常消息里（不对外泄露）
        assertFalse(ex.getMessage().contains("CONCURRENT_MODIFICATION"));
    }

    @Test
    @DisplayName("异常消息不含上游细节与租户信息（只带固定文案）")
    void errorMessageLeaksNothing() {
        RetrievalOutcome outcome = new RetrievalOutcome();
        outcome.record(failed(RetrievalInfraCode.INFRA_UNAVAILABLE), "VECTOR", 3L);

        KnowledgeRetrievalUnavailableException ex = assertThrows(KnowledgeRetrievalUnavailableException.class,
                () -> outcome.assertServicable(false));
        assertEquals("知识库检索暂不可用，请稍后重试", ex.getMessage());
        assertFalse(ex.getMessage().contains("tenant"));
        assertFalse(ex.getMessage().contains("knowledge="));
    }

    private static KnowledgeRetrievalState state(RetrievalOutcome outcome, boolean hasResults) {
        if (!outcome.hasFailure()) {
            return hasResults ? KnowledgeRetrievalState.ALLOW : KnowledgeRetrievalState.DENY;
        }
        return hasResults && !outcome.allAttemptedFailed()
                ? KnowledgeRetrievalState.ALLOW : KnowledgeRetrievalState.ERROR;
    }
}