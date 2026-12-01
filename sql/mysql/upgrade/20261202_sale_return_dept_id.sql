-- ============================================================
-- ERP 销售退货 部门归属列 + 数据权限注册 升级脚本（2026-12-02）
-- 配套：L130 erp_sale_return 数据权限注册（L128 的收尾项）
-- 说明：
--  1) erp_sale_return 原先只有 creator、无 dept_id，注册进数据权限后 DEPT 范围（部门非空 + 不看自己）
--     两个条件皆为空会触发框架 fail-fast，故 L128 曾回退其注册。本脚本补齐 dept_id 列，使其可被注册。
--  2) 存量回填口径：按 creator 的**当前**部门回填（与既有 12 张表的触发器口径一致，不做历史部门追溯）。
--  3) 触发器与既有 trg_erp_sale_order_dept 等同款：BEFORE INSERT，仅在 dept_id 为空时按 creator 部门填充。
--     采用单语句触发器体（FOR EACH ROW SET ...），避免 DELIMITER 依赖，脚本可被 JDBC / mysql 客户端任意执行。
-- 幂等性：列按 information_schema.COLUMNS 守卫；触发器按 information_schema.TRIGGERS 守卫；可重复执行
-- ============================================================

-- 1) dept_id 列（可空，存量回填后仍有 NULL 表示创建人不存在或本人无部门）
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_sale_return' AND COLUMN_NAME='dept_id');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE erp_sale_return ADD COLUMN dept_id BIGINT NULL DEFAULT NULL COMMENT ''所属部门编号（触发器按 creator 部门填充，供数据权限 DEPT 范围使用）'' AFTER tenant_id',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2) 存量回填：按 creator 当前部门（仅回填 dept_id 为空的行，不覆盖已有值）
UPDATE erp_sale_return r
    JOIN system_users u ON u.id = CAST(r.creator AS UNSIGNED) AND u.deleted = 0
SET r.dept_id = u.dept_id
WHERE r.dept_id IS NULL
  AND u.dept_id IS NOT NULL;

-- 3) 触发器：新建退货单时按创建人部门自动填充（与 trg_erp_sale_order_dept 同款）
--    注：CREATE TRIGGER 不支持 prepared statement 协议（ERROR 1295），故用 DROP IF EXISTS + 直接建，
--    重建结果与首次一致，效果幂等；单语句触发器体（FOR EACH ROW SET ...），不依赖 DELIMITER。
DROP TRIGGER IF EXISTS trg_erp_sale_return_dept;
CREATE TRIGGER trg_erp_sale_return_dept BEFORE INSERT ON erp_sale_return FOR EACH ROW
SET NEW.dept_id = IFNULL(NEW.dept_id, (SELECT u.dept_id FROM system_users u WHERE u.id = CAST(NEW.creator AS UNSIGNED) LIMIT 1));

-- 核验（执行后手动查看）：
-- SELECT COUNT(*) AS total, SUM(dept_id IS NULL) AS no_dept FROM erp_sale_return;
-- SELECT id, no, creator, dept_id FROM erp_sale_return ORDER BY id;
-- 回滚：
-- DROP TRIGGER IF EXISTS trg_erp_sale_return_dept;
-- ALTER TABLE erp_sale_return DROP COLUMN dept_id;
