-- ============================================================
-- 拓普售后退款改造 升级脚本（2026-11-28）
-- 配套改动：售后退款单 erp_sale_refund + 退货单售后三字段/关闭标记
-- 说明：
--  1) 新建 erp_sale_refund 退款单：状态 0待退款/1成功/2失败可重试/3取消，
--     成功后回填 receipt_id（负数冲抵收款单），invoice_red_flag 红冲标记本期只置值
--  2) erp_sale_return 加 after_sale_type(1退货退款/2仅退款)、goods_finished、refund_finished、
--     closed/closed_time（售后关闭双条件校验用，goods_finished/refund_finished 只许服务层回写）
--  3) 字典：退款单状态、售后类型、红冲标记（幂等条件插入）
-- 幂等性：L77 已改为可重跑——CREATE TABLE IF NOT EXISTS；退货单新增列按 information_schema 守卫；字典为条件插入。重复执行安全。
-- ============================================================

-- 1. 售后退款单表
CREATE TABLE IF NOT EXISTS `erp_sale_refund` (
    `id`               bigint       NOT NULL AUTO_INCREMENT COMMENT '编号',
    `no`               varchar(50)  NOT NULL COMMENT '退款单号',
    `return_id`        bigint       NOT NULL COMMENT '销售退货单编号（关联 erp_sale_return.id）',
    `return_no`        varchar(50)  DEFAULT NULL COMMENT '销售退货单号（冗余）',
    `order_id`         bigint       DEFAULT NULL COMMENT '销售订单编号（冗余，关联 erp_sale_order.id）',
    `order_no`         varchar(50)  DEFAULT NULL COMMENT '销售订单号（冗余）',
    `customer_id`      bigint       NOT NULL COMMENT '客户编号（关联 erp_customer.id）',
    `account_id`       bigint       DEFAULT NULL COMMENT '结算账户编号（退款账户）',
    `refund_price`     decimal(18,4) NOT NULL COMMENT '退款金额，单位：元（正数）',
    `status`           tinyint      NOT NULL DEFAULT 0 COMMENT '退款状态：0待退款、1成功、2失败可重试、3取消',
    `fail_reason`      varchar(500) DEFAULT NULL COMMENT '失败原因（status=2 时记录）',
    `receipt_id`       bigint       DEFAULT NULL COMMENT '冲抵收款单编号（关联 erp_finance_receipt.id，成功后回填）',
    `refund_time`      datetime     DEFAULT NULL COMMENT '退款成功时间',
    `invoice_red_flag` tinyint      NOT NULL DEFAULT 0 COMMENT '红冲标记：0无需红冲、1待红冲、2已红冲（本期只置标记，不生成红字发票）',
    `remark`           varchar(500) DEFAULT NULL COMMENT '备注',
    `creator`          varchar(64)  DEFAULT '' COMMENT '创建者',
    `create_time`      datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`          varchar(64)  DEFAULT '' COMMENT '更新者',
    `update_time`      datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`          bit(1)       NOT NULL DEFAULT b'0' COMMENT '是否删除',
    `tenant_id`        bigint       NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (`id`),
    KEY `idx_no` (`no`),
    KEY `idx_return_id` (`return_id`),
    KEY `idx_customer_id` (`customer_id`),
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE = InnoDB COMMENT 'ERP 售后退款单';

-- 2. 退货单售后字段（L77：逐列存在性守卫，可重跑）
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'erp_sale_return' AND COLUMN_NAME = 'after_sale_type');
SET @ddl := IF(@col_exists = 0, 'ALTER TABLE `erp_sale_return` ADD COLUMN `after_sale_type` tinyint NOT NULL DEFAULT 1 COMMENT ''售后类型：1退货退款、2仅退款'' AFTER `refund_price`', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'erp_sale_return' AND COLUMN_NAME = 'goods_finished');
SET @ddl := IF(@col_exists = 0, 'ALTER TABLE `erp_sale_return` ADD COLUMN `goods_finished` bit(1) NOT NULL DEFAULT b''0'' COMMENT ''货物环节完成标记（MES 退货收货上架完成回写，只许服务层写）'' AFTER `after_sale_type`', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'erp_sale_return' AND COLUMN_NAME = 'refund_finished');
SET @ddl := IF(@col_exists = 0, 'ALTER TABLE `erp_sale_return` ADD COLUMN `refund_finished` bit(1) NOT NULL DEFAULT b''0'' COMMENT ''退款环节完成标记（退款足额后服务层回写，只许服务层写）'' AFTER `goods_finished`', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'erp_sale_return' AND COLUMN_NAME = 'closed');
SET @ddl := IF(@col_exists = 0, 'ALTER TABLE `erp_sale_return` ADD COLUMN `closed` bit(1) NOT NULL DEFAULT b''0'' COMMENT ''售后是否关闭'' AFTER `refund_finished`', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'erp_sale_return' AND COLUMN_NAME = 'closed_time');
SET @ddl := IF(@col_exists = 0, 'ALTER TABLE `erp_sale_return` ADD COLUMN `closed_time` datetime DEFAULT NULL COMMENT ''售后关闭时间'' AFTER `closed`', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3.1 字典：退款单状态
INSERT INTO system_dict_type (name, type, status, remark, creator, create_time, updater, update_time, deleted)
SELECT 'ERP售后退款单状态', 'erp_sale_refund_status', 0, '', 'admin', NOW(), 'admin', NOW(), 0
WHERE NOT EXISTS (SELECT 1 FROM system_dict_type WHERE type = 'erp_sale_refund_status' AND deleted = 0);
INSERT INTO system_dict_data (sort, label, value, dict_type, status, color_type, css_class, remark, creator, create_time, updater, update_time, deleted)
SELECT t.sort, t.label, t.value, 'erp_sale_refund_status', 0, t.color, '', '', 'admin', NOW(), 'admin', NOW(), 0
FROM (
    SELECT 1 AS sort, '待退款' AS label, '0' AS value, 'primary' AS color UNION ALL
    SELECT 2, '成功',    '1', 'success' UNION ALL
    SELECT 3, '失败可重试', '2', 'warning' UNION ALL
    SELECT 4, '取消',    '3', 'info'
) t
WHERE NOT EXISTS (SELECT 1 FROM system_dict_data WHERE dict_type = 'erp_sale_refund_status' AND value = t.value AND deleted = 0);

-- 3.2 字典：售后类型
INSERT INTO system_dict_type (name, type, status, remark, creator, create_time, updater, update_time, deleted)
SELECT 'ERP售后类型', 'erp_sale_return_after_sale_type', 0, '', 'admin', NOW(), 'admin', NOW(), 0
WHERE NOT EXISTS (SELECT 1 FROM system_dict_type WHERE type = 'erp_sale_return_after_sale_type' AND deleted = 0);
INSERT INTO system_dict_data (sort, label, value, dict_type, status, color_type, css_class, remark, creator, create_time, updater, update_time, deleted)
SELECT t.sort, t.label, t.value, 'erp_sale_return_after_sale_type', 0, t.color, '', '', 'admin', NOW(), 'admin', NOW(), 0
FROM (
    SELECT 1 AS sort, '退货退款' AS label, '1' AS value, 'primary' AS color UNION ALL
    SELECT 2, '仅退款', '2', 'warning'
) t
WHERE NOT EXISTS (SELECT 1 FROM system_dict_data WHERE dict_type = 'erp_sale_return_after_sale_type' AND value = t.value AND deleted = 0);

-- 3.3 字典：红冲标记
INSERT INTO system_dict_type (name, type, status, remark, creator, create_time, updater, update_time, deleted)
SELECT 'ERP退款单红冲标记', 'erp_sale_refund_invoice_red_flag', 0, '', 'admin', NOW(), 'admin', NOW(), 0
WHERE NOT EXISTS (SELECT 1 FROM system_dict_type WHERE type = 'erp_sale_refund_invoice_red_flag' AND deleted = 0);
INSERT INTO system_dict_data (sort, label, value, dict_type, status, color_type, css_class, remark, creator, create_time, updater, update_time, deleted)
SELECT t.sort, t.label, t.value, 'erp_sale_refund_invoice_red_flag', 0, t.color, '', '', 'admin', NOW(), 'admin', NOW(), 0
FROM (
    SELECT 1 AS sort, '无需红冲' AS label, '0' AS value, 'info' AS color UNION ALL
    SELECT 2, '待红冲', '1', 'warning' UNION ALL
    SELECT 3, '已红冲', '2', 'success'
) t
WHERE NOT EXISTS (SELECT 1 FROM system_dict_data WHERE dict_type = 'erp_sale_refund_invoice_red_flag' AND value = t.value AND deleted = 0);
