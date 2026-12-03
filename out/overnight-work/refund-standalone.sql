-- 独立退款单：单表扩展（存量回填 refund_type=1）
ALTER TABLE `erp_sale_refund`
    MODIFY COLUMN `return_id` BIGINT NULL COMMENT '销售退货单编号（type=1 必填；type=2 必须为空）',
    ADD COLUMN `refund_type` TINYINT NOT NULL DEFAULT 1 COMMENT '1 退货退款 / 2 独立退款',
    ADD COLUMN `reason` VARCHAR(255) NULL COMMENT '独立退款原因（type=2 必填）',
    ADD COLUMN `after_sale_id` BIGINT NULL COMMENT '关联售后记录编号（仅引用）';
UPDATE `erp_sale_refund` SET `refund_type` = 1 WHERE `refund_type` IS NULL OR `refund_type` = 0;
-- 回滚：
-- ALTER TABLE `erp_sale_refund` DROP COLUMN `after_sale_id`, DROP COLUMN `reason`, DROP COLUMN `refund_type`,
--   MODIFY COLUMN `return_id` BIGINT NOT NULL COMMENT '销售退货单编号';
