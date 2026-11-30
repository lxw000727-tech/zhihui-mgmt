-- ============================================================
-- ERP 销售退货 退款收口留痕列 升级脚本（2026-11-30）
-- 配套：L75 退款收口接口（口径 b：保留累计口径 + 人工确认完成）
-- 说明：
--  1) 人工确认退款完成（PUT /erp/sale-return/confirm-refund-finished）置 refund_finished=1 时留痕：
--     操作人 / 时间 / 备注 三列。累计退款达上限的自动置位不写这三列（为 NULL），据此区分自动/人工来源。
--  2) 三列均可空，不改既有列、不动数据。
-- 幂等性：按 information_schema.COLUMNS 条件判断，可重复执行（与 20261130_work_order_order_source_index.sql 同款守卫）
-- ============================================================

-- 1) refund_confirm_user_id：人工确认操作人编号（关联 system_users.id）
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_sale_return' AND COLUMN_NAME='refund_confirm_user_id');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE erp_sale_return ADD COLUMN refund_confirm_user_id BIGINT NULL DEFAULT NULL COMMENT ''人工确认退款完成的操作人编号（自动置位为 NULL）'' AFTER closed_time',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2) refund_confirm_time：人工确认时间
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_sale_return' AND COLUMN_NAME='refund_confirm_time');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE erp_sale_return ADD COLUMN refund_confirm_time DATETIME NULL DEFAULT NULL COMMENT ''人工确认退款完成时间'' AFTER refund_confirm_user_id',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3) refund_confirm_remark：人工确认备注（≤200 字）
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_sale_return' AND COLUMN_NAME='refund_confirm_remark');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE erp_sale_return ADD COLUMN refund_confirm_remark VARCHAR(200) NULL DEFAULT NULL COMMENT ''人工确认退款完成备注'' AFTER refund_confirm_time',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 核验（执行后手动查看）：应返回 3 行
-- SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_sale_return' AND COLUMN_NAME LIKE 'refund_confirm_%';
