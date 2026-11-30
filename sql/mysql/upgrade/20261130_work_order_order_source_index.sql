-- ============================================================
-- MES 工单来源单号索引 升级脚本（2026-11-30）
-- 配套：第①项整改 L55 —— 销售订单关闭/反审核校验改当前读（SELECT ... FOR UPDATE）
-- 说明：
--  1) 下推生成工单与流转校验均按 order_source_code + order_source_type 定位工单。
--     此前该两列无索引，FOR UPDATE 只能全表扫描，并锁定扫描命中的行及间隙
--     （InnoDB 在 RR 下对未命中索引的扫描会加间隙锁），数据量增长后锁范围与持锁时间都会放大。
--  2) 索引名 idx_order_source_code_type；列顺序 code 在前——两列均为等值条件，
--     前缀 order_source_code 亦可单独支撑「按来源单号查工单」的既有查询。
-- 幂等性：按 information_schema.STATISTICS 条件判断，可重复执行
-- ============================================================

SET @has_idx := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='mes_pro_work_order'
      AND INDEX_NAME='idx_order_source_code_type');
SET @ddl := IF(@has_idx=0,
    'ALTER TABLE mes_pro_work_order ADD INDEX idx_order_source_code_type (order_source_code, order_source_type)',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
