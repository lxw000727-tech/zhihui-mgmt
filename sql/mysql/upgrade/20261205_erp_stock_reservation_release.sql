-- 阶段二第 5 部分：预占超时释放（ISSUE-111）。可重跑。
-- 预占状态：0=有效预占；1=超时已释放；2=随审核释放（预占转扣减）
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'erp_sale_out'
                     AND COLUMN_NAME = 'reserved_released');
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE erp_sale_out ADD COLUMN reserved_released TINYINT NOT NULL DEFAULT 0 COMMENT ''预占状态：0有效/1超时释放/2随审核释放''',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @idx_exists = (SELECT COUNT(*) FROM information_schema.STATISTICS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'erp_sale_out'
                     AND INDEX_NAME = 'idx_sale_out_reservation_scan');
SET @ddl2 = IF(@idx_exists = 0,
    'ALTER TABLE erp_sale_out ADD INDEX idx_sale_out_reservation_scan (tenant_id, status, reserved_released, create_time)',
    'SELECT 1');
PREPARE stmt2 FROM @ddl2;
EXECUTE stmt2;
DEALLOCATE PREPARE stmt2;

-- 站内通知模板（预占超时释放）
INSERT INTO system_notify_template (name, code, nickname, content, type, params, status, remark,
                                    creator, create_time, updater, update_time, deleted)
SELECT '预占超时释放', 'stock_reservation_released', '库存管理系统',
       '销售出库单 {outNo} 超过 {hours} 小时未审核，已自动释放其占用的库存预占（订单 {orderNo}）。',
       1, '["outNo","hours","orderNo"]', 0, '阶段二第 5 部分',
       'system', NOW(), 'system', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM system_notify_template
                                 WHERE code = 'stock_reservation_released' AND deleted = 0) t);

-- 审计表：预占释放留痕（谁、哪张单、多少量、为什么）
CREATE TABLE IF NOT EXISTS erp_stock_reservation_release (
  id BIGINT NOT NULL AUTO_INCREMENT,
  sale_out_id BIGINT NOT NULL COMMENT '销售出库单编号',
  sale_out_no VARCHAR(32) DEFAULT NULL,
  order_id BIGINT DEFAULT NULL,
  product_id BIGINT NOT NULL,
  warehouse_id BIGINT NOT NULL,
  release_count DECIMAL(24, 6) NOT NULL COMMENT '释放的预占数量',
  reason VARCHAR(64) NOT NULL DEFAULT 'TIMEOUT' COMMENT 'TIMEOUT/MANUAL',
  tenant_id BIGINT NOT NULL DEFAULT 0,
  creator VARCHAR(64) DEFAULT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updater VARCHAR(64) DEFAULT NULL,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted BIT(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (id),
  KEY idx_reservation_release_out (sale_out_id),
  KEY idx_reservation_release_tenant (tenant_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='预占释放审计';