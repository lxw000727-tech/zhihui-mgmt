package cn.iocoder.yudao.module.system.service.auth;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.system.enums.logger.LoginResultEnum;
import cn.iocoder.yudao.module.system.service.logger.LoginLogService;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 阶段三：风险触发式验证码 —— 计数口径 / 跨租户 / 成功清除 / 窗口（基于登录日志，H2）
 */
@Import({AccountUnlockService.class, AccountUnlockServiceCaptchaTest.JdbcTemplateTestConfiguration.class})
class AccountUnlockServiceCaptchaTest extends BaseDbUnitTest {

    @TestConfiguration
    static class JdbcTemplateTestConfiguration {
        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }
    }

    private static final long TENANT_A = 1L;
    private static final long TENANT_B = 100L;
    private static final String USERNAME = "admin";
    private static final long USER_ID_A = 9500L;
    private static final long USER_ID_B = 9700L;
    private static final int ADMIN = UserTypeEnum.ADMIN.getValue();
    private static final int SUCCESS = LoginResultEnum.SUCCESS.getResult();
    private static final int BAD_CREDENTIALS = LoginResultEnum.BAD_CREDENTIALS.getResult();
    private static final int USER_DISABLED = LoginResultEnum.USER_DISABLED.getResult();
    private static final int CAPTCHA_ERROR = LoginResultEnum.CAPTCHA_CODE_ERROR.getResult();

    @Resource
    private AccountUnlockService accountUnlockService;
    @Resource
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private LoginLogService loginLogService;

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("密码失败 1 次即触发；跨租户同名互不影响")
    void testSingleFailureTriggersAndTenantIsolation() {
        seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(1));

        assertTrue(accountUnlockService.isCaptchaRequired(TENANT_A, USERNAME, USER_ID_A));
        assertFalse(accountUnlockService.isCaptchaRequired(TENANT_B, USERNAME, USER_ID_B));
    }

    @Test
    @DisplayName("成功登录作为基线：失败后成功，再登录不再要求验证码（清除触发状态）")
    void testSuccessClearsTrigger() {
        seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(5));
        seed(TENANT_A, USERNAME, USER_ID_A, SUCCESS, minutesAgo(3));

        assertFalse(accountUnlockService.isCaptchaRequired(TENANT_A, USERNAME, USER_ID_A));
    }

    @Test
    @DisplayName("非密码失败不计入：验证码失败(31)、撞锁(20)、无 user_id 的账密失败均不触发")
    void testNonPasswordFailuresNotCounted() {
        for (int i = 1; i <= 5; i++) {
            seed(TENANT_A, USERNAME, USER_ID_A, CAPTCHA_ERROR, minutesAgo(i));
            seed(TENANT_A, USERNAME, USER_ID_A, USER_DISABLED, minutesAgo(i));
            seed(TENANT_A, USERNAME, null, BAD_CREDENTIALS, minutesAgo(i));
        }

        assertFalse(accountUnlockService.isCaptchaRequired(TENANT_A, USERNAME, USER_ID_A));
    }

    @Test
    @DisplayName("窗口外失败失效：31 分钟前的密码失败不触发")
    void testFailuresOutsideWindowExpire() {
        seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(31));

        assertFalse(accountUnlockService.isCaptchaRequired(TENANT_A, USERNAME, USER_ID_A));
    }

    @Test
    @DisplayName("配置项默认值：触发阈值 1、窗口 30 分钟")
    void testDefaultConfig() {
        assertEquals(1, accountUnlockService.getCaptchaFailThreshold());
        assertEquals(30, accountUnlockService.getCaptchaWindowMinutes());
    }

    // ==================== 夹具 ====================

    private void seed(long tenantId, String username, Long userId, int result, LocalDateTime createTime) {
        jdbcTemplate.update("INSERT INTO system_login_log (log_type, trace_id, user_id, user_type, username, result, "
                        + "user_ip, user_agent, create_time, update_time, creator, updater, deleted, tenant_id) "
                        + "VALUES (?, '', ?, ?, ?, ?, '127.0.0.1', 'test', ?, ?, null, null, 0, ?)",
                100, userId == null ? 0L : userId, ADMIN, username, result, createTime, createTime, tenantId);
    }

    private LocalDateTime minutesAgo(int minutes) {
        return LocalDateTime.now().minusMinutes(minutes);
    }

}