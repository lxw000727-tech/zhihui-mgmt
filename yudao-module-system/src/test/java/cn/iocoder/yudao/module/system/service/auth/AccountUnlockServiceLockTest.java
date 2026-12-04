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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * L127：账号锁定计数机制修复
 *
 * 计数键 (tenant_id, username)；仅密码失败（result=10 且 user_id 命中）计入；
 * 滚动窗口默认 30 分钟 / 3 次；撞锁(20)、验证码(31)、无用户(空 user_id) 均不计入；
 * 解锁记录按调用方租户写入，且解锁后基线前移。
 *
 * 用例直接用 SQL 种子行构造登录日志，不经过真实登录，避免「锁定期间尝试续期」污染计数。
 */
@Import({AccountUnlockService.class, AccountUnlockServiceLockTest.JdbcTemplateTestConfiguration.class})
class AccountUnlockServiceLockTest extends BaseDbUnitTest {

    /**
     * BaseDbUnitTest 只装载 MyBatis，不引入 JdbcTemplate 自动配置；
     * AccountUnlockService 依赖 JdbcTemplate，这里基于测试数据源显式提供
     */
    @TestConfiguration
    static class JdbcTemplateTestConfiguration {

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }

    }

    private static final long TENANT_A = 1L;
    private static final long TENANT_B = 100L;
    private static final String USERNAME = "test";
    private static final long USER_ID_A = 9007L;
    private static final long USER_ID_B = 9707L;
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

    // ==================== ① 窗口内密码失败达阈值 → 锁定 ====================

    @Test
    @DisplayName("窗口内 3 次密码失败 → 锁定；2 次 → 未锁")
    void testPasswordFailuresReachThreshold() {
        seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(1));
        seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(2));
        assertFalse(accountUnlockService.isLocked(TENANT_A, USERNAME, USER_ID_A), "2 次不应锁定");

        seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(3));
        assertTrue(accountUnlockService.isLocked(TENANT_A, USERNAME, USER_ID_A), "3 次应锁定");
    }

    // ==================== ② 跨租户同名互不影响 ====================

    @Test
    @DisplayName("跨租户同名：租户 A 的失败不锁租户 B 的同名账号")
    void testCrossTenantIsolation() {
        for (int i = 1; i <= 3; i++) {
            seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(i));
        }

        assertTrue(accountUnlockService.isLocked(TENANT_A, USERNAME, USER_ID_A));
        assertFalse(accountUnlockService.isLocked(TENANT_B, USERNAME, USER_ID_B), "不同租户不应被连带");
    }

    @Test
    @DisplayName("跨租户同名：无用户编号（用户不存在）的失败不喂给任何租户")
    void testCrossTenantNoUserIdDoesNotFeed() {
        for (int i = 1; i <= 5; i++) {
            seed(TENANT_A, USERNAME, null, BAD_CREDENTIALS, minutesAgo(i));
        }

        assertFalse(accountUnlockService.isLocked(TENANT_A, USERNAME, USER_ID_A));
        assertFalse(accountUnlockService.isLocked(TENANT_B, USERNAME, USER_ID_B));
    }

    // ==================== ③ 非密码失败不计入 ====================

    @Test
    @DisplayName("验证码失败(31)、撞锁记录(20)、用户不存在(空 user_id) 任意多次都不计入")
    void testNonPasswordFailuresNotCounted() {
        for (int i = 1; i <= 5; i++) {
            seed(TENANT_A, USERNAME, USER_ID_A, CAPTCHA_ERROR, minutesAgo(i));
            seed(TENANT_A, USERNAME, USER_ID_A, USER_DISABLED, minutesAgo(i));
            seed(TENANT_A, USERNAME, null, BAD_CREDENTIALS, minutesAgo(i));
        }

        assertFalse(accountUnlockService.isLocked(TENANT_A, USERNAME, USER_ID_A));
    }

    @Test
    @DisplayName("撞锁记录不续期：锁定后不断撞锁，窗口内密码失败计数仍为 3，不因撞锁而累加")
    void testLockedAttemptsDoNotExtend() {
        for (int i = 1; i <= 3; i++) {
            seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(20 + i)); // 窗口内
        }
        assertTrue(accountUnlockService.isLocked(TENANT_A, USERNAME, USER_ID_A));

        // 撞锁记录（20）不计入，即使发生在刚刚
        for (int i = 0; i < 5; i++) {
            seed(TENANT_A, USERNAME, USER_ID_A, USER_DISABLED, minutesAgo(0));
        }
        assertEquals(3, failCountInWindow(TENANT_A, USERNAME, USER_ID_A, 30),
                "撞锁记录不应增加失败计数，失败数应仍为 3");
    }

    // ==================== ④ 窗口外自动失效 ====================

    @Test
    @DisplayName("窗口外失败自动失效：3 次失败都在 31 分钟前 → 不锁")
    void testFailuresOutsideWindowExpire() {
        for (int i = 1; i <= 3; i++) {
            seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(31 + i));
        }

        assertFalse(accountUnlockService.isLocked(TENANT_A, USERNAME, USER_ID_A), "窗口外失败应失效");
    }

    @Test
    @DisplayName("窗口滑动：窗口内有 2 次新失败 + 窗口外 3 次旧失败 → 只数 2 次，不锁")
    void testSlidingWindowCountsOnlyInside() {
        for (int i = 1; i <= 3; i++) {
            seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(60 + i));
        }
        seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(5));
        seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(6));

        assertFalse(accountUnlockService.isLocked(TENANT_A, USERNAME, USER_ID_A));
        assertEquals(2, failCountInWindow(TENANT_A, USERNAME, USER_ID_A, 30), "只有窗口内的 2 次计入");
    }

    // ==================== ⑤ 成功登录 / 解锁 使基线前移 ====================

    @Test
    @DisplayName("成功登录作基线：3 次失败后一次成功，再 2 次失败 → 不锁（基线已前移）")
    void testSuccessResetsBaseline() {
        for (int i = 1; i <= 3; i++) {
            seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(10 + i));
        }
        seed(TENANT_A, USERNAME, USER_ID_A, SUCCESS, minutesAgo(8));
        seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(2));
        seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(1));

        assertFalse(accountUnlockService.isLocked(TENANT_A, USERNAME, USER_ID_A));
    }

    @Test
    @DisplayName("解锁：写入行 tenant_id 取当前租户上下文，且解锁后基线前移不再锁")
    void testUnlockWritesTenantAndMovesBaseline() {
        for (int i = 1; i <= 3; i++) {
            seed(TENANT_B, USERNAME, USER_ID_B, BAD_CREDENTIALS, minutesAgo(i));
        }
        TenantContextHolder.setTenantId(TENANT_B);

        assertTrue(accountUnlockService.unlock(USERNAME, USER_ID_B, "admin"));

        Long tenantId = jdbcTemplate.queryForObject(
                "SELECT tenant_id FROM system_account_unlock WHERE username = ?", Long.class, USERNAME);
        assertEquals(TENANT_B, tenantId, "解锁记录必须写入调用方租户，不得硬编码 1");
        assertFalse(accountUnlockService.isLocked(TENANT_B, USERNAME, USER_ID_B), "解锁后基线前移");
    }

    @Test
    @DisplayName("解锁幂等：未锁定账号调用 unlock 返回 false 且不写入记录")
    void testUnlockNotLockedReturnsFalse() {
        TenantContextHolder.setTenantId(TENANT_A);

        assertFalse(accountUnlockService.unlock(USERNAME, USER_ID_A, "admin"));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM system_account_unlock", Integer.class));
    }

    @Test
    @DisplayName("解锁仅作用于本租户：租户 A 解锁不影响租户 B 的锁定状态")
    void testUnlockIsTenantScoped() {
        for (int i = 1; i <= 3; i++) {
            seed(TENANT_A, USERNAME, USER_ID_A, BAD_CREDENTIALS, minutesAgo(i));
            seed(TENANT_B, USERNAME, USER_ID_B, BAD_CREDENTIALS, minutesAgo(i));
        }
        TenantContextHolder.setTenantId(TENANT_A);

        assertTrue(accountUnlockService.unlock(USERNAME, USER_ID_A, "admin"));

        assertFalse(accountUnlockService.isLocked(TENANT_A, USERNAME, USER_ID_A));
        assertTrue(accountUnlockService.isLocked(TENANT_B, USERNAME, USER_ID_B), "另一租户仍应锁定");
    }

    @Test
    @DisplayName("配置项默认值：阈值 3、窗口 30 分钟")
    void testDefaultConfig() {
        assertEquals(3, accountUnlockService.getMaxFailCount());
        assertEquals(30, accountUnlockService.getWindowMinutes());
    }

    @Test
    @DisplayName("L138：null 租户显式拒绝（fail-fast），不再依赖 SQL 永不匹配语义")
    void testNullTenantFailFast() {
        assertThrows(IllegalArgumentException.class,
                () -> accountUnlockService.isLocked(null, USERNAME, USER_ID_A));
        assertThrows(IllegalArgumentException.class,
                () -> accountUnlockService.isCaptchaRequired(null, USERNAME, USER_ID_A));
    }

    @Test
    @DisplayName("上线硬化：无租户上下文时 isLocked/unlock 均 fail-fast，不再静默回退租户 1")
    void testNullTenantContextFailFast() {
        TenantContextHolder.clear();
        assertThrows(IllegalArgumentException.class,
                () -> accountUnlockService.isLocked(USERNAME, USER_ID_A));
        assertThrows(IllegalArgumentException.class,
                () -> accountUnlockService.unlock(USERNAME, USER_ID_A, "admin"));
    }

    // ==================== 夹具 ====================

    private void seed(long tenantId, String username, Long userId, int result, LocalDateTime createTime) {
        jdbcTemplate.update("INSERT INTO system_login_log (log_type, trace_id, user_id, user_type, username, result, "
                        + "user_ip, user_agent, create_time, update_time, creator, updater, deleted, tenant_id) "
                        + "VALUES (?, '', ?, ?, ?, ?, '127.0.0.1', 'test', ?, ?, null, null, 0, ?)",
                100, userId == null ? 0L : userId, ADMIN, username, result, createTime, createTime, tenantId);
    }

    /** 窗口内密码失败计数（与被测实现同口径，用于断言计数本身） */
    private int failCountInWindow(long tenantId, String username, long userId, int windowMinutes) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM system_login_log WHERE tenant_id = ? AND username = ? "
                        + "AND user_type = ? AND result = ? AND user_id = ? AND create_time > ?",
                Integer.class, tenantId, username, ADMIN, BAD_CREDENTIALS, userId,
                LocalDateTime.now().minusMinutes(windowMinutes));
    }

    private static LocalDateTime minutesAgo(int minutes) {
        return LocalDateTime.now().minusMinutes(minutes);
    }

}