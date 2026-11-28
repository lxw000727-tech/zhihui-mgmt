-- ============================================================
-- 订单分批发货 升级脚本（2026-11-28）
-- 场景：一个销售订单分多个批次出库（每批一张出库单、独立审核），
--       全部批次发完订单才从「部分发货」变为「已发货」
-- 幂等：DDL 条件判断 + 重算幂等，可重复执行
-- ============================================================

-- 1. 订单发货状态（独立于审核状态的进度维度）
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_sale_order' AND COLUMN_NAME='delivery_status');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE erp_sale_order ADD COLUMN delivery_status tinyint NOT NULL DEFAULT 0 COMMENT ''发货状态：0未发货 1部分发货 2已发货（全部批次发完）'' AFTER closed_time',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. 出库单批次号（同订单内序号：第 1 批 / 第 2 批 / ...）
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_sale_out' AND COLUMN_NAME='batch_no');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE erp_sale_out ADD COLUMN batch_no int NULL COMMENT ''出库批次号（同订单内序号）'' AFTER order_no',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3. 存量重算：按已审核出库单口径（out_count 口径与已审核一致时可用）
--    全部行 out_count >= count → 2 已发货；存在已审核出库单 → 1 部分发货；否则 0
UPDATE erp_sale_order o
SET o.delivery_status = CASE
    WHEN NOT EXISTS (SELECT 1 FROM erp_sale_order_items i
                     WHERE i.order_id = o.id AND i.deleted = 0 AND IFNULL(i.out_count, 0) < i.count)
        THEN 2
    WHEN EXISTS (SELECT 1 FROM erp_sale_out so
                 WHERE so.order_id = o.id AND so.deleted = 0 AND so.status = 20)
        THEN 1
    ELSE 0 END
WHERE o.deleted = 0 AND o.status = 20;

-- 4. 存量出库单批次号回填（按订单分组编号）
UPDATE erp_sale_out so
JOIN (
    SELECT id, ROW_NUMBER() OVER (PARTITION BY order_id ORDER BY id) AS rn
    FROM erp_sale_out WHERE deleted = 0 AND batch_no IS NULL
) t ON t.id = so.id
SET so.batch_no = t.rn;

-- 5. 字典：发货状态
INSERT INTO system_dict_data (sort, label, value, dict_type, status, color_type, css_class, remark, creator, create_time, updater, update_time, deleted)
SELECT * FROM (
    SELECT 1 AS sort, '未发货' AS label, '0' AS value, 'erp_sale_delivery_status' AS dict_type, 0 AS status, 'info' AS color_type, '' AS css_class, '' AS remark, 'admin' AS creator, NOW() AS create_time, 'admin' AS updater, NOW() AS update_time, 0 AS deleted
    UNION ALL SELECT 2, '部分发货', '1', 'erp_sale_delivery_status', 0, 'warning', '', '', 'admin', NOW(), 'admin', NOW(), 0
    UNION ALL SELECT 3, '已发货', '2', 'erp_sale_delivery_status', 0, 'success', '', '', 'admin', NOW(), 'admin', NOW(), 0
) tmp
WHERE NOT EXISTS (SELECT 1 FROM system_dict_data WHERE dict_type = 'erp_sale_delivery_status' AND deleted = 0);

INSERT INTO system_dict_type (name, type, status, remark, creator, create_time, updater, update_time, deleted)
SELECT 'ERP 销售订单发货状态', 'erp_sale_delivery_status', 0, '', 'admin', NOW(), 'admin', NOW(), 0
WHERE NOT EXISTS (SELECT 1 FROM system_dict_type WHERE type = 'erp_sale_delivery_status' AND deleted = 0);

-- 6. MES 销售出库单加 ERP 关联单号（与退货单对齐）
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='mes_wm_product_sales' AND COLUMN_NAME='erp_out_no');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE mes_wm_product_sales ADD COLUMN erp_out_no varchar(64) NULL COMMENT ''ERP 销售出库单号（XSCK）'' AFTER sales_order_code',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
