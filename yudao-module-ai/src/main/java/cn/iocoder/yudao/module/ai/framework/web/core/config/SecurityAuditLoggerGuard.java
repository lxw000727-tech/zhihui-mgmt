package cn.iocoder.yudao.module.ai.framework.web.core.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeSecurityMetrics;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 安全审计 logger 守卫：保证 {@code KB_SECURITY_AUDIT} 不会被全局降噪关掉。
 *
 * <p>启动时检查：若有效级别高于 INFO（如被 root 配成 WARN/ERROR/OFF），强制钉回 INFO 并告警，
 * 同时确保 additivity=true（否父亲 appender 不会输出）。日志侧不做采样；限流若启用必须计数丢弃
 * （见 {@link KnowledgeSecurityMetrics#recordAuditDropped(int)}）。
 */
@Slf4j
@Component
public class SecurityAuditLoggerGuard {

    @PostConstruct
    public void enforceAuditLogger() {
        org.slf4j.Logger raw = LoggerFactory.getLogger(KnowledgeSecurityMetrics.AUDIT_LOGGER_NAME);
        if (!(raw instanceof Logger logger)) {
            log.warn("[SecurityAuditLoggerGuard] 非 Logback 实现，无法校验 {} 级别", KnowledgeSecurityMetrics.AUDIT_LOGGER_NAME);
            return;
        }
        if (!logger.isInfoEnabled()) {
            log.error("[SecurityAuditLoggerGuard] 安全审计 logger 被降噪（effectiveLevel={}），强制恢复为 INFO："
                    + "否定/越权探测日志不可关闭", logger.getEffectiveLevel());
            logger.setLevel(Level.INFO);
        }
        if (!logger.isAdditive()) {
            log.warn("[SecurityAuditLoggerGuard] 安全审计 logger additivity=false，恢复为 true 以输出到根 appender");
            logger.setAdditive(true);
        }
        log.info("[SecurityAuditLoggerGuard] 安全审计 logger={} level={} additive={}",
                KnowledgeSecurityMetrics.AUDIT_LOGGER_NAME, logger.getEffectiveLevel(), logger.isAdditive());
    }
}