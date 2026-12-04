package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 安全审计日志纪律：独立 logger、级别分工（越权探测 WARN / 真不存在 INFO）、
 * 必含字段齐全、不记 payload、防日志注入、不做采样（每条否定一行）。
 */
class SecurityAuditLoggingTest {

    private ListAppender<ILoggingEvent> appender;
    private Logger auditLogger;
    private KnowledgeSecurityMetrics metrics;

    @BeforeEach
    void setUp() {
        auditLogger = (Logger) LoggerFactory.getLogger(KnowledgeSecurityMetrics.AUDIT_LOGGER_NAME);
        // 测试内固定 INFO 以捕获两类级别
        auditLogger.setLevel(Level.INFO);
        appender = new ListAppender<>();
        appender.start();
        auditLogger.addAppender(appender);

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        StaticListableBeanFactory factory = new StaticListableBeanFactory();
        factory.addBean("meterRegistry", registry);
        metrics = new KnowledgeSecurityMetrics(factory.getBeanProvider(io.micrometer.core.instrument.MeterRegistry.class));
    }

    @AfterEach
    void tearDown() {
        auditLogger.detachAppender(appender);
    }

    @Test
    @DisplayName("越权探测（TENANT_SCOPE_MISS）记 WARN，真不存在记 INFO")
    void tenantScopeMissIsWarnAndNotFoundIsInfo() {
        metrics.recordDeny(new KnowledgeFilterDeniedException(KnowledgeDenyCode.KB_NOT_FOUND,
                KnowledgeDenyInternalReason.TENANT_SCOPE_MISS, "库在当前租户不存在"), 9506L, 1L, 14L);
        metrics.recordDeny(new KnowledgeFilterDeniedException(KnowledgeDenyCode.KB_NOT_FOUND,
                KnowledgeDenyInternalReason.TRUE_NOT_FOUND, "库在当前租户不存在"), 9506L, 1L, 999999L);

        List<ILoggingEvent> events = appender.list;
        assertEquals(2, events.size(), "每条否定恰好一行，不得采样/丢弃");
        assertEquals(Level.WARN, events.get(0).getLevel());
        assertEquals(Level.INFO, events.get(1).getLevel());
        assertTrue(events.get(0).getFormattedMessage().contains("internal_reason=tenant_scope_miss"));
        assertTrue(events.get(1).getFormattedMessage().contains("internal_reason=true_not_found"));
    }

    @Test
    @DisplayName("必含字段齐全：request_id/trace_id、tenant_id、actor、target_kb_id、internal_reason、external_code、decision、query_phase")
    void requiredFieldsPresent() {
        metrics.recordDeny(new KnowledgeFilterDeniedException(KnowledgeDenyCode.KB_NOT_FOUND,
                KnowledgeDenyInternalReason.TENANT_SCOPE_MISS, "x"), 9506L, 1L, 14L,
                KnowledgeSecurityMetrics.QueryPhase.READ);

        String line = appender.list.get(0).getFormattedMessage();
        for (String field : List.of("request_id=", "trace_id=", "tenant_id=1", "actor=9506",
                "target_kb_id=14", "internal_reason=tenant_scope_miss", "external_code=KB_NOT_FOUND",
                "decision=DENY", "query_phase=READ", "event=KB_PERMISSION_DENY")) {
            assertTrue(line.contains(field), "缺少字段 " + field + " 行=" + line);
        }
    }

    @Test
    @DisplayName("写路径否定标 query_phase=WRITE")
    void writePhaseIsTagged() {
        metrics.recordDeny(new KnowledgeFilterDeniedException(KnowledgeDenyCode.TENANT_MISMATCH,
                KnowledgeDenyInternalReason.ENTRY_TENANT_MISMATCH, "跨租户"), null, 1L, 14L,
                KnowledgeSecurityMetrics.QueryPhase.WRITE);

        String line = appender.list.get(0).getFormattedMessage();
        assertTrue(line.contains("query_phase=WRITE"));
        assertTrue(line.contains("actor=anonymous"));
    }

    @Test
    @DisplayName("防日志注入：换行/控制字符被清洗，单条事件不会裂成多行")
    void logInjectionIsNeutralised() {
        // 模拟被污染的 trace（真实场景来自请求头）
        String malicious = "abc\nINFO event=fake decision=ALLOW\r\t\u0007xyz";
        String sanitized = KnowledgeSecurityMetrics.safe(malicious);

        assertFalse(sanitized.contains("\n"));
        assertFalse(sanitized.contains("\r"));
        assertFalse(sanitized.contains("\t"));
        assertTrue(sanitized.contains("_"), "控制字符应替换为下划线");
        assertEquals("-", KnowledgeSecurityMetrics.safe(""));
        assertEquals("-", KnowledgeSecurityMetrics.safe(null));
    }

    @Test
    @DisplayName("超长字段被截断到 128，避免日志膨胀")
    void longFieldIsTruncated() {
        String longValue = "a".repeat(500);
        assertEquals(128, KnowledgeSecurityMetrics.safe(longValue).length());
    }

    @Test
    @DisplayName("不记 payload：审计行不含 KB 内容/query/token 字样")
    void noPayloadInAuditLine() {
        metrics.recordDeny(new KnowledgeFilterDeniedException(KnowledgeDenyCode.ROLE_UNBOUND,
                KnowledgeDenyInternalReason.NO_ROLE_BINDING, "当前角色未绑定该知识库"), 9506L, 1L, 14L);

        String line = appender.list.get(0).getFormattedMessage();
        assertFalse(line.toLowerCase().contains("token"));
        assertFalse(line.contains("content"));
        assertFalse(line.contains("query="));
        assertFalse(line.contains("授权"));
    }

    @Test
    @DisplayName("id 规范化：非法/空 id 记为 -，不接受原始字符串")
    void idsAreNormalised() {
        metrics.recordDeny(new KnowledgeFilterDeniedException(KnowledgeDenyCode.KB_NOT_FOUND,
                KnowledgeDenyInternalReason.TRUE_NOT_FOUND, "x"), null, null, null);
        String line = appender.list.get(0).getFormattedMessage();
        assertTrue(line.contains("target_kb_id=- "));
        assertTrue(line.contains("tenant_id=- "));
        assertTrue(line.contains("actor=anonymous"));
    }

    @Test
    @DisplayName("日志不做限流：丢弃计数接口存在但当前恒为 0（无静默丢弃）")
    void noSilentDrops() {
        metrics.recordDeny(new KnowledgeFilterDeniedException(KnowledgeDenyCode.KB_NOT_FOUND,
                KnowledgeDenyInternalReason.TRUE_NOT_FOUND, "x"), 1L, 1L, 2L);
        metrics.recordAuditDropped(0);
        assertEquals(1, appender.list.size());
        assertTrue(appender.list.stream().map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.joining("\n")).contains("internal_reason=true_not_found"));
    }
}