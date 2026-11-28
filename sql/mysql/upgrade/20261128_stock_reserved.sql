-- ============================================================
-- 库存预占/订单终态/退货关联 升级脚本（2026-11-28）
-- 配套：A1 ERP 层预占 + A2 MES 层预占 + B 退货关联 + C 订单关闭
-- 幂等性：DDL 用条件判断，可重复执行
-- ============================================================

-- ========== A1: ERP 库存预占 ==========
-- 1. erp_stock 加预占字段
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_stock' AND COLUMN_NAME='reserved_count');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE erp_stock ADD COLUMN reserved_count decimal(18,4) NOT NULL DEFAULT 0 COMMENT ''预占数量（未审核销售出库单占用），可用量 = count - reserved_count'' AFTER count',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. 存量数据初始化：未审核销售出库单的行 → 预占占用（保证审核/删除时预占账实相符）
UPDATE erp_stock s
JOIN (
    SELECT oi.product_id, oi.warehouse_id, SUM(oi.count) AS reserved
    FROM erp_sale_out o
    JOIN erp_sale_out_items oi ON oi.out_id = o.id AND oi.deleted = 0
    WHERE o.deleted = 0 AND o.status = 10
    GROUP BY oi.product_id, oi.warehouse_id
) t ON t.product_id = s.product_id AND t.warehouse_id = s.warehouse_id
SET s.reserved_count = t.reserved
WHERE s.reserved_count = 0;

-- ========== A2: MES 库存预占 ==========
-- 3. mes_wm_material_stock 加预占字段
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='mes_wm_material_stock' AND COLUMN_NAME='reserved_quantity');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE mes_wm_material_stock ADD COLUMN reserved_quantity decimal(18,4) NOT NULL DEFAULT 0 COMMENT ''预占数量（拣货明细锁定），可用量 = quantity - reserved_quantity'' AFTER quantity',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4. 存量数据初始化：进行中（未完成未取消）销售出库单的拣货明细 → 预占锁定
UPDATE mes_wm_material_stock ms
JOIN (
    SELECT d.material_stock_id, SUM(d.quantity) AS reserved
    FROM mes_wm_product_sales_detail d
    JOIN mes_wm_product_sales s ON s.id = d.sales_id AND s.deleted = 0
    WHERE d.deleted = 0 AND s.status NOT IN (4, 5) AND d.material_stock_id IS NOT NULL
    GROUP BY d.material_stock_id
) t ON t.material_stock_id = ms.id
SET ms.reserved_quantity = t.reserved
WHERE ms.reserved_quantity = 0;

-- ========== B: MES 销售退货单来源关联 ==========
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='mes_wm_return_sales' AND COLUMN_NAME='erp_return_no');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE mes_wm_return_sales ADD COLUMN erp_return_no varchar(64) NULL COMMENT ''ERP 销售退货单号（XSTH）'' AFTER sales_order_code, ADD COLUMN erp_out_no varchar(64) NULL COMMENT ''ERP 销售出库单号（XSCK，原发货出口）'' AFTER erp_return_no',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ========== C: ERP 销售订单关闭终态 ==========
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_sale_order' AND COLUMN_NAME='closed');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE erp_sale_order ADD COLUMN closed bit(1) NOT NULL DEFAULT 0 COMMENT ''是否已关闭'' AFTER return_count, ADD COLUMN closed_time datetime NULL COMMENT ''关闭时间'' AFTER closed',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- ========== 并发防超扣加固（2026-11-28 第四批） ==========
-- 1. 合并历史重复库存行（并发建档竞态产物）：数量/预占累加到组内最小 id 行，其余软删
UPDATE mes_wm_material_stock keep
JOIN (
    SELECT MIN(id) AS mid, SUM(quantity) AS sq, SUM(IFNULL(reserved_quantity,0)) AS sr
    FROM mes_wm_material_stock
    WHERE deleted = 0 AND tenant_id = 100
    GROUP BY item_id, warehouse_id, location_id, area_id, IFNULL(batch_id,0), IFNULL(vendor_id,0)
    HAVING COUNT(*) > 1
) g ON keep.id = g.mid
SET keep.quantity = g.sq, keep.reserved_quantity = g.sr;

UPDATE mes_wm_material_stock s
JOIN (
    SELECT item_id, warehouse_id, location_id, area_id, IFNULL(batch_id,0) AS b, IFNULL(vendor_id,0) AS v, MIN(id) AS mid
    FROM mes_wm_material_stock
    WHERE deleted = 0 AND tenant_id = 100
    GROUP BY item_id, warehouse_id, location_id, area_id, IFNULL(batch_id,0), IFNULL(vendor_id,0)
    HAVING COUNT(*) > 1
) g ON s.item_id = g.item_id AND s.warehouse_id = g.warehouse_id AND s.location_id = g.location_id
   AND s.area_id = g.area_id AND IFNULL(s.batch_id,0) = g.b AND IFNULL(s.vendor_id,0) = g.v AND s.id != g.mid
SET s.deleted = 1
WHERE s.deleted = 0;

-- 2. 库存行唯一索引（函数列包住可空列；库存行从不软删，deleted 恒 0）
SET @has_uk := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='mes_wm_material_stock' AND INDEX_NAME='uk_wm_stock');
SET @ddl := IF(@has_uk=0,
    'ALTER TABLE mes_wm_material_stock ADD UNIQUE KEY uk_wm_stock (item_id, warehouse_id, (IFNULL(location_id,0)), (IFNULL(area_id,0)), (IFNULL(batch_id,0)), (IFNULL(vendor_id,0)), deleted, tenant_id)',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
