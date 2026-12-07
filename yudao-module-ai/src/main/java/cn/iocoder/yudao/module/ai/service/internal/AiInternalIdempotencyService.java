package cn.iocoder.yudao.module.ai.service.internal;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 内部端点幂等台账（阶段三第 9 部分）。
 *
 * <p>配额按 {@code (tenant, requestId, endpoint)} 只处理一次：双跑（Python 与影子对照）
 * 用同一 requestId，不会重复计数。
 *
 * @author 智慧管理平台
 */
@Slf4j
@Service
public class AiInternalIdempotencyService {

    @Resource
    private JdbcTemplate jdbcTemplate;

    /**
     * 占位。
     *
     * @return true = 首次（可以继续处理）；false = 已处理过（调用方应直接返回幂等结果）
     */
    public boolean tryAcquire(Long tenantId, String requestId, String endpoint) {
        if (requestId == null || requestId.isBlank()) {
            return true;
        }
        try {
            jdbcTemplate.update("INSERT INTO ai_internal_request_log (tenant_id, request_id, endpoint, creator) "
                    + "VALUES (?,?,?,'internal')", tenantId, requestId, endpoint);
            return true;
        } catch (DuplicateKeyException ex) {
            log.info("[idempotency][tenant={} requestId={} endpoint={} 已处理，幂等跳过]",
                    tenantId, requestId, endpoint);
            return false;
        }
    }

}