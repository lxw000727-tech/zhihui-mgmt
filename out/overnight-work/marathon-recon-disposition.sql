-- 阶段5：对账差异处置流（只改差异记录，不动库存）
ALTER TABLE `erp_stock_recon_diff`
    ADD COLUMN `status` TINYINT NOT NULL DEFAULT 0 COMMENT '0待处理 1已确认 2已忽略',
    ADD COLUMN `handler_id` BIGINT NULL COMMENT '处置人',
    ADD COLUMN `handle_time` DATETIME NULL COMMENT '处置时间',
    ADD COLUMN `handle_remark` VARCHAR(500) NULL COMMENT '处置备注';
-- 回滚：
-- ALTER TABLE `erp_stock_recon_diff` DROP COLUMN `status`, DROP COLUMN `handler_id`, DROP COLUMN `handle_time`, DROP COLUMN `handle_remark`;
