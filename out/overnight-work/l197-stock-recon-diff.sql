-- 库存对账巡检差异记录表（只写差异，不修改任何业务库存表）
CREATE TABLE IF NOT EXISTS `erp_stock_recon_diff` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` BIGINT NOT NULL COMMENT '租户编号',
  `batch_no` VARCHAR(32) NOT NULL COMMENT '巡检批次号',
  `check_type` VARCHAR(32) NOT NULL COMMENT '核对类型：STOCK_COUNT/RESERVED_COUNT',
  `product_id` BIGINT NOT NULL COMMENT '产品编号',
  `warehouse_id` BIGINT NOT NULL COMMENT '仓库编号',
  `ledger_value` DECIMAL(24,6) NOT NULL COMMENT '台账值',
  `calculated_value` DECIMAL(24,6) NOT NULL COMMENT '流水/占用计算值',
  `diff_value` DECIMAL(24,6) NOT NULL COMMENT '差额=台账值-计算值',
  `check_time` DATETIME NOT NULL COMMENT '巡检时间',
  `remark` VARCHAR(255) DEFAULT NULL COMMENT '备注',
  `creator` VARCHAR(64) DEFAULT NULL,
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` VARCHAR(64) DEFAULT NULL,
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` BIT(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_stock_recon_batch_key` (`tenant_id`,`batch_no`,`check_type`,`product_id`,`warehouse_id`),
  KEY `idx_stock_recon_batch` (`tenant_id`,`batch_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='ERP 库存对账差异记录';
