-- C2 原始订单层（留痕 + 行级追溯）
-- 幂等：CREATE TABLE IF NOT EXISTS；ALTER 前查 information_schema
USE `ruoyi-vue-pro`;

CREATE TABLE IF NOT EXISTS `erp_raw_order` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `customer_no` varchar(64) NOT NULL COMMENT '客户单号',
  `customer_id` bigint NOT NULL COMMENT '客户编号',
  `source_channel` varchar(32) DEFAULT NULL COMMENT '来源渠道',
  `doc_type` tinyint NOT NULL COMMENT '单据类型：1 要货计划 2 采购订单',
  `version` int NOT NULL DEFAULT 1 COMMENT '版本号（每次接收 +1）',
  `file_url` varchar(512) DEFAULT NULL COMMENT '原文件附件',
  `received_time` datetime DEFAULT NULL COMMENT '接收时间',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0 未转 1 部分转 2 全转 3 关闭 4 作废',
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_raw_order_biz` (`tenant_id`, `customer_id`, `customer_no`, `doc_type`),
  UNIQUE KEY `uk_raw_version` (`tenant_id`, `customer_id`, `customer_no`, `doc_type`, `version`),
  KEY `idx_raw_order_status` (`tenant_id`, `status`),
  KEY `idx_raw_order_received` (`tenant_id`, `received_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='ERP 原始订单主单';

CREATE TABLE IF NOT EXISTS `erp_raw_order_item` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `raw_order_id` bigint NOT NULL COMMENT '原始主单编号',
  `line_no` int DEFAULT NULL COMMENT '行号',
  `customer_item_code` varchar(64) DEFAULT NULL COMMENT '客户料号原文',
  `product_id` bigint DEFAULT NULL COMMENT '匹配的内部物料编号（可改，审计）',
  `quantity` decimal(18,2) NOT NULL COMMENT '原始数量',
  `customer_price` decimal(18,2) DEFAULT NULL COMMENT '客户参考价（只提示，不作默认成交价）',
  `delivery_date` date DEFAULT NULL COMMENT '要求交付日期',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0 未转 1 部分转 2 全转 3 取消 4 关闭',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_raw_item_order` (`raw_order_id`),
  KEY `idx_raw_item_customer_code` (`tenant_id`, `customer_item_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='ERP 原始订单子单';

CREATE TABLE IF NOT EXISTS `erp_raw_order_convert_map` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `raw_item_id` bigint NOT NULL COMMENT '原始行编号',
  `sale_order_id` bigint DEFAULT NULL COMMENT '生成的销售订单编号',
  `sale_order_item_id` bigint DEFAULT NULL COMMENT '生成的销售订单行编号',
  `converted_count` decimal(18,2) NOT NULL COMMENT '本次转换数量（反向映射为负数）',
  `convert_time` datetime DEFAULT NULL COMMENT '转换时间',
  `convert_user_id` bigint DEFAULT NULL COMMENT '转换人',
  `idempotency_key` varchar(96) NOT NULL COMMENT '幂等键（唯一，重复提交返回首次结果）',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_convert_raw_item` (`raw_item_id`),
  KEY `idx_convert_sale_order` (`sale_order_id`),
  UNIQUE KEY `uk_convert_idem` (`tenant_id`, `idempotency_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='ERP 原始订单转换映射';

CREATE TABLE IF NOT EXISTS `erp_customer_item_map` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `customer_id` bigint NOT NULL COMMENT '客户编号',
  `customer_item_code` varchar(64) NOT NULL COMMENT '客户料号',
  `product_id` bigint NOT NULL COMMENT '内部物料编号',
  `effective_start` date NOT NULL COMMENT '生效开始日期',
  `effective_end` date DEFAULT NULL COMMENT '生效结束日期（空=长期）',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0 启用 1 停用',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_customer_item` (`tenant_id`, `customer_id`, `customer_item_code`, `effective_start`),
  KEY `idx_customer_item_customer` (`tenant_id`, `customer_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='ERP 客户物料对照表';

-- 销售订单行冗余原始行 id（追溯）
SET @col_exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'erp_sale_order_items' AND COLUMN_NAME = 'source_item_id'
);
SET @ddl := IF(@col_exists = 0,
  'ALTER TABLE `erp_sale_order_items` ADD COLUMN `source_item_id` bigint NULL COMMENT ''原始订单行编号（C2 追溯）'' AFTER `order_id`',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;