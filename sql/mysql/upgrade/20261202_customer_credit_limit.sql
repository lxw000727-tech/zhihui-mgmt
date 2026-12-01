-- 阶段二：客户信用额度（C2 超信用拦截）
-- 幂等：先查 information_schema，再 ALTER；已于 2026-12-02 02:2x 在本地库执行。
USE `ruoyi-vue-pro`;

SET @col_exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'erp_customer' AND COLUMN_NAME = 'credit_limit'
);
SET @ddl := IF(@col_exists = 0,
  'ALTER TABLE `erp_customer` ADD COLUMN `credit_limit` decimal(18,2) NULL COMMENT ''信用额度（NULL=不控制；0=零额度）'' AFTER `tax_percent`',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
