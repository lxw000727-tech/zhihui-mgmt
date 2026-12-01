-- ============================================================
-- 登录锁定计数 复合索引 升级脚本（2026-12-01）
-- 配套：L127 账号锁定计数机制修复
-- 说明：
--  1) isLocked 现按 (tenant_id, username, user_type, result, create_time) 统计最近窗口内的密码失败，
--     原先的 idx_username(username) + idx_create_time(create_time) 无法支撑该组合，需补复合索引。
--  2) 索引名 idx_tenant_username_time；列顺序 tenant_id → username 为等值条件（选择性最高），
--     create_time 放最后支撑范围过滤；username 前缀亦可支撑「按账号查日志」的既有查询。
--  3) 不改表结构、不加唯一约束，纯索引；回滚见文件末尾注释。
-- 幂等性：按 information_schema.STATISTICS 条件判断，可重复执行
-- ============================================================

SET @has_idx := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='system_login_log'
      AND INDEX_NAME='idx_tenant_username_time');
SET @ddl := IF(@has_idx=0,
    'ALTER TABLE system_login_log ADD INDEX idx_tenant_username_time (tenant_id, username, create_time)',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 回滚：ALTER TABLE system_login_log DROP INDEX idx_tenant_username_time;