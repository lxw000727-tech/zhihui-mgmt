package cn.iocoder.yudao.module.system.service.auth;

import cn.hutool.core.lang.Assert;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.system.enums.logger.LoginResultEnum;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 平台定制：账号登录锁定服务
 *
 * 规则（L127 修定稿）：
 * 1. 计数键为 (tenant_id, username)，跨租户同名账号互不影响
 * 2. 仅「密码错误」计入账号锁：result = 10 且 user_id 命中该租户下该用户名的用户；
 *    用户不存在（user_id 为空）、验证码失败（31）、撞锁记录（20）一律不计入
 * 3. 滚动窗口：仅统计最近 window-minutes 分钟内的密码失败，窗口外自动失效；
 *    同时保留基线重置语义——上次成功登录或上次解锁之后的失败才计入（取两者与窗口起点的较晚者）
 * 4. unlock 按调用方租户上下文写入 tenant_id，不再硬编码
 *
 * 计数直接复用 system_login_log（后台审计天然留存），本服务只管理"解锁标记"。
 * 注意：走 JdbcTemplate 原生 SQL，不经 MyBatis-Plus 租户插件，因此租户条件必须显式写入 SQL。
 */
@Service
@Slf4j
public class AccountUnlockService {

    /** 连续失败锁定阈值，默认 3 次 */
    private static final int DEFAULT_MAX_FAIL_COUNT = 3;

    /** 滚动窗口（分钟），默认 30 分钟 */
    private static final int DEFAULT_WINDOW_MINUTES = 30;

    /** 风险触发验证码的密码失败阈值，默认 1 次 */
    private static final int DEFAULT_CAPTCHA_FAIL_THRESHOLD = 1;

    /** 风险触发验证码的统计窗口（分钟），默认 30 分钟 */
    private static final int DEFAULT_CAPTCHA_WINDOW_MINUTES = 30;

    /** 后台管理员用户类型（UserTypeEnum.ADMIN） */
    private static final int USER_TYPE_ADMIN = 2;

    @Value("${yudao.login-lock.max-fail-count:" + DEFAULT_MAX_FAIL_COUNT + "}")
    private int maxFailCount = DEFAULT_MAX_FAIL_COUNT;

    @Value("${yudao.login-lock.window-minutes:" + DEFAULT_WINDOW_MINUTES + "}")
    private int windowMinutes = DEFAULT_WINDOW_MINUTES;

    @Value("${yudao.login-captcha.fail-threshold:" + DEFAULT_CAPTCHA_FAIL_THRESHOLD + "}")
    private int captchaFailThreshold = DEFAULT_CAPTCHA_FAIL_THRESHOLD;

    @Value("${yudao.login-captcha.window-minutes:" + DEFAULT_CAPTCHA_WINDOW_MINUTES + "}")
    private int captchaWindowMinutes = DEFAULT_CAPTCHA_WINDOW_MINUTES;

    @Resource
    private JdbcTemplate jdbcTemplate;

    /**
     * 判断账号是否处于锁定状态
     *
     * @param tenantId 租户编号（计数键的一部分）；L138 起必须非空，为 null 时显式拒绝（fail-fast，
     *                 避免 SQL 中 tenant_id = NULL 永不匹配的隐式语义）
     * @param username 用户名
     * @param userId   该租户下该用户名的用户编号；仅作精确性校验，为 null 时按用户名匹配（兼容无用户编号的调用场景）
     */
    public boolean isLocked(Long tenantId, String username, Long userId) {
        return countPasswordFailures(tenantId, username, userId, windowMinutes) >= maxFailCount;
    }

    /**
     * 风险触发式验证码：同一 (tenant_id, username) 在滚动窗口内密码失败达到阈值后，后续登录必须携带验证码。
     *
     * 计数口径与 L127 锁定完全一致（仅密码失败 result=10 且 user_id 命中；成功登录/解锁作为基线自动清除触发状态）。
     * 是否需要验证码只由本方法按登录日志现算，请求参数中的任何自报标志一律不采信。
     */
    public boolean isCaptchaRequired(Long tenantId, String username, Long userId) {
        return countPasswordFailures(tenantId, username, userId, captchaWindowMinutes) >= captchaFailThreshold;
    }

    /**
     * 统计基线之后的密码失败次数。
     * 基线 = max(上次成功登录, 上次解锁, 窗口起点)；因此成功登录后计数自动清零。
     */
    private int countPasswordFailures(Long tenantId, String username, Long userId, int window) {
        // L138：租户必须非空，显式 fail-fast（与 L128 口径一致）；SQL 中 tenant_id = NULL 永不匹配，语义不直观
        Assert.notNull(tenantId, "tenantId 不能为空");
        LocalDateTime windowStart = LocalDateTime.now().minusMinutes(window);
        // 基线：上次成功登录 / 上次解锁 与 窗口起点 取较晚者；无基线时用窗口起点
        LocalDateTime baseline = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(x.t), ?) FROM (" +
                "  SELECT MAX(create_time) AS t FROM system_login_log" +
                "   WHERE tenant_id = ? AND username = ? AND user_type = ? AND result = ?" +
                "  UNION ALL" +
                "  SELECT MAX(unlock_time) FROM system_account_unlock" +
                "   WHERE tenant_id = ? AND username = ? AND deleted = 0" +
                " ) x",
                LocalDateTime.class,
                windowStart, tenantId, username, USER_TYPE_ADMIN, LoginResultEnum.SUCCESS.getResult(),
                tenantId, username);
        if (baseline == null || baseline.isBefore(windowStart)) {
            baseline = windowStart;
        }
        // 仅密码失败计入：result = 密码错误，且带 user_id（用户存在）；撞锁(20)、验证码(31)、无用户(空 user_id) 均不计
        Integer failCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM system_login_log" +
                " WHERE tenant_id = ? AND username = ? AND user_type = ? AND result = ?" +
                "   AND user_id IS NOT NULL AND user_id > 0" +
                "   AND (? IS NULL OR user_id = ?)" +
                "   AND create_time > ?",
                Integer.class,
                tenantId, username, USER_TYPE_ADMIN, LoginResultEnum.BAD_CREDENTIALS.getResult(),
                userId, userId, baseline);
        return failCount != null ? failCount : 0;
    }

    /**
     * 判断账号是否处于锁定状态（按当前租户上下文）
     */
    public boolean isLocked(String username, Long userId) {
        return isLocked(resolveTenantId(), username, userId);
    }

    /**
     * 解锁账号：写入解锁标记（审计留痕），租户取调用方租户上下文
     *
     * @return 是否写入了解锁记录（本就未锁定时返回 false）
     */
    public boolean unlock(String username, Long userId, String operator) {
        Long tenantId = resolveTenantId();
        if (!isLocked(tenantId, username, userId)) {
            return false;
        }
        jdbcTemplate.update(
                "INSERT INTO system_account_unlock(username, unlock_by, unlock_time, creator, updater, deleted, tenant_id) " +
                "VALUES (?, ?, NOW(), ?, ?, 0, ?)", username, operator, operator, operator, tenantId);
        log.info("[unlock][账号({}) 已由({})解锁，租户({})]", username, operator, tenantId);
        return true;
    }

    /**
     * 取当前租户：必须非空（fail-fast）。
     *
     * 原实现回退为 1，会在无租户上下文的系统调用里静默读写租户 1，属于 fail-open 默认值；
     * 登录链路均在 TenantContextHolder 设置后调用，正常行为不受影响。
     */
    private Long resolveTenantId() {
        Long tenantId = TenantContextHolder.getTenantId();
        Assert.notNull(tenantId, "tenantId 不能为空");
        return tenantId;
    }

    /** 供单测断言配置项生效 */
    int getMaxFailCount() {
        return maxFailCount;
    }

    /** 供单测断言配置项生效 */
    int getWindowMinutes() {
        return windowMinutes;
    }

    /** 供单测断言配置项生效 */
    int getCaptchaFailThreshold() {
        return captchaFailThreshold;
    }

    /** 供单测断言配置项生效 */
    int getCaptchaWindowMinutes() {
        return captchaWindowMinutes;
    }

}