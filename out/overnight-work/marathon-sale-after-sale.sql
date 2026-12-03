-- 阶段9：售后/索赔独立记录（只记录，不触发库存/资金）
CREATE TABLE IF NOT EXISTS `erp_sale_after_sale` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `order_id` BIGINT NOT NULL COMMENT '销售订单编号',
    `order_no` VARCHAR(64) NULL,
    `customer_id` BIGINT NULL,
    `customer_name` VARCHAR(255) NULL,
    `type` TINYINT NOT NULL COMMENT '1质量索赔 2补发 3维修 9其他',
    `description` VARCHAR(1000) NOT NULL COMMENT '问题描述',
    `status` TINYINT NOT NULL DEFAULT 0 COMMENT '0待处理 1处理中 2已关闭',
    `result` VARCHAR(1000) NULL COMMENT '处理结果',
    `related_no` VARCHAR(128) NULL COMMENT '关联退货/退款单号（文本引用）',
    `creator` VARCHAR(64) DEFAULT '',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updater` VARCHAR(64) DEFAULT '',
    `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted` BIT(1) NOT NULL DEFAULT b'0',
    `tenant_id` BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_order` (`order_id`),
    KEY `idx_customer` (`customer_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='ERP 售后/索赔记录';
