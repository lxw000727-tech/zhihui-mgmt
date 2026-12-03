package cn.iocoder.yudao.module.ai.service.audit;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.controller.admin.audit.vo.AiAuditDailyStatsRespVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.AUDIT_DATE_RANGE_INVALID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AiAuditDailyStatsServiceTest {

    private AiAuditDailyStatsService service;
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        TenantContextHolder.setTenantId(1L);
        jdbcTemplate = mock(JdbcTemplate.class);
        service = new AiAuditDailyStatsService();
        ReflectionTestUtils.setField(service, "jdbcTemplate", jdbcTemplate);
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("按日聚合：总数/独立用户/拒答/审计类型")
    @SuppressWarnings("unchecked")
    void testAggregate() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("day", "2026-12-03", "total", 10L, "users", 3L, "refused", 2L)))
                .thenReturn(List.of(
                        Map.of("day", "2026-12-03", "audit_type", "AI_BIZ_QUERY", "cnt", 8L),
                        Map.of("day", "2026-12-03", "audit_type", "AI_BIZ_DENY", "cnt", 2L)));
        List<AiAuditDailyStatsRespVO> result = service.getDailyStats(
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3));
        assertEquals(1, result.size());
        assertEquals("2026-12-03", result.get(0).getDate());
        assertEquals(10L, result.get(0).getTotalCalls());
        assertEquals(3L, result.get(0).getDistinctUsers());
        assertEquals(2L, result.get(0).getRefusedCount());
        assertEquals(8L, result.get(0).getAuditTypeCounts().get("AI_BIZ_QUERY"));
        assertTrue(result.get(0).getToolCounts().isEmpty());
    }

    @Test
    @DisplayName("无数据返回空数组")
    @SuppressWarnings("unchecked")
    void testEmpty() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of()).thenReturn(List.of());
        assertTrue(service.getDailyStats(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2)).isEmpty());
    }

    @Test
    @DisplayName("跨度超过 92 天拒绝")
    void testRangeTooLong() {
        ServiceException ex = assertThrows(ServiceException.class, () -> service.getDailyStats(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 1)));
        assertEquals(AUDIT_DATE_RANGE_INVALID.getCode(), ex.getCode());
    }
}
