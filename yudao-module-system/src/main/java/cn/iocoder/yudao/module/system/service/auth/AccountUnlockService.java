package cn.iocoder.yudao.module.system.service.auth;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 拓普定制：账号登录锁定服务
 *
 * 规则：同一账号（后台管理员）自上次登录成功或上次解锁后，密码连续错误达 3 次，
 * 登录即被锁定；仅总经理（gm）或 IT 主管（it_admin）可在用户管理中解锁。
 * 失败记录直接复用 system_login_log（后台审计天然留存），本服务只管理"解锁标记"。
 */
@Service
@Slf4j
public class AccountUnlockService {

    /** 连续失败锁定阈值 */
    public static final int MAX_FAIL_COUNT = 3;

    @Resource
    private JdbcTemplate jdbcTemplate;

    /**
     * 判断账号是否处于锁定状态
     */
    public boolean isLocked(String username) {
        Integer locked = jdbcTemplate.queryForObject(
                "SELECT IF(COUNT(*) >= ?, 1, 0) FROM system_login_log l " +
                "WHERE l.username = ? AND l.user_type = 2 AND l.result <> 0 " +
                "  AND l.create_time > COALESCE((SELECT MAX(x.t) FROM (" +
                "     SELECT MAX(create_time) AS t FROM system_login_log WHERE username = ? AND user_type = 2 AND result = 0 " +
                "     UNION ALL " +
                "     SELECT MAX(unlock_time) FROM system_account_unlock WHERE username = ? AND deleted = 0" +
                "   ) x), '1970-01-01 00:00:00')",
                Integer.class, MAX_FAIL_COUNT, username, username, username);
        return locked != null && locked == 1;
    }

    /**
     * 解锁账号：写入解锁标记（审计留痕）
     *
     * @return 是否写入了解锁记录（本就未锁定时返回 false）
     */
    public boolean unlock(String username, String operator) {
        if (!isLocked(username)) {
            return false;
        }
        jdbcTemplate.update(
                "INSERT INTO system_account_unlock(username, unlock_by, unlock_time, creator, updater, deleted, tenant_id) " +
                "VALUES (?, ?, NOW(), ?, ?, 0, 1)", username, operator, operator, operator);
        log.info("[unlock][账号({}) 已由({})解锁]", username, operator);
        return true;
    }
}
