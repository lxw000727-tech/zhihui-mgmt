-- ============================================================
-- ERP 开票管理 建表 + 加列脚本（2026-12-02）
-- 配套：第⑤项 开票管理（销项/进项、蓝字/红字、作废、单据已开票额回写）
-- 说明：
--  1) 新建 erp_finance_invoice：一张发票一条记录，红字票必须关联原蓝字票与一张退款成功的退款单
--  2) erp_sale_out / erp_purchase_in 各加 invoice_price（已开票只读回写列，默认 0）
--  3) 发票号同租户唯一由唯一索引 uk_invoice_no(tenant_id, invoice_no) 兜底
-- 幂等性：表 IF NOT EXISTS、列与索引按 information_schema 守卫，可重复执行
-- ============================================================

CREATE TABLE IF NOT EXISTS `erp_finance_invoice` (
    `id`                  bigint        NOT NULL AUTO_INCREMENT COMMENT '编号',
    `invoice_type`        tinyint       NOT NULL COMMENT '发票类型：1 销项 2 进项',
    `invoice_no`          varchar(32)   NOT NULL COMMENT '发票号码',
    `invoice_code`        varchar(32)   NULL DEFAULT NULL COMMENT '发票代码',
    `issue_date`          date          NOT NULL COMMENT '开票日期',
    `biz_type`            tinyint       NOT NULL COMMENT '业务类型：1 销售出库 2 采购入库',
    `biz_id`              bigint        NULL DEFAULT NULL COMMENT '业务单据编号',
    `biz_no`              varchar(32)   NULL DEFAULT NULL COMMENT '业务单据号',
    `order_id`            bigint        NULL DEFAULT NULL COMMENT '订单编号',
    `order_no`            varchar(32)   NULL DEFAULT NULL COMMENT '订单号',
    `party_id`            bigint        NULL DEFAULT NULL COMMENT '往来单位编号（销项=客户、进项=供应商）',
    `party_name`          varchar(128)  NULL DEFAULT NULL COMMENT '往来单位名称',
    `amount_without_tax`  decimal(18,2) NULL DEFAULT NULL COMMENT '不含税金额',
    `tax_amount`          decimal(18,2) NULL DEFAULT NULL COMMENT '税额',
    `total_amount`        decimal(18,2) NULL DEFAULT NULL COMMENT '价税合计',
    `is_red`              tinyint       NOT NULL DEFAULT 0 COMMENT '是否红字：0 蓝字 1 红字',
    `original_invoice_id` bigint        NULL DEFAULT NULL COMMENT '原蓝字发票编号（红字必填）',
    `refund_id`           bigint        NULL DEFAULT NULL COMMENT '退款单编号（红字必填）',
    `refund_no`           varchar(32)   NULL DEFAULT NULL COMMENT '退款单号',
    `status`              tinyint       NOT NULL DEFAULT 0 COMMENT '状态：0 正常 1 已作废',
    `file_url`            varchar(512)  NULL DEFAULT NULL COMMENT '发票附件',
    `remark`              varchar(255)  NULL DEFAULT NULL COMMENT '备注',
    `creator`             varchar(64)   NULL DEFAULT '' COMMENT '创建者',
    `create_time`         datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`             varchar(64)   NULL DEFAULT '' COMMENT '更新者',
    `update_time`         datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`             bit(1)        NOT NULL DEFAULT b'0' COMMENT '是否删除',
    `tenant_id`           bigint        NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (`id`)
) ENGINE = InnoDB COMMENT = 'ERP 财务发票';

-- 同租户发票号唯一
SET @has_idx := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_finance_invoice' AND INDEX_NAME='uk_invoice_no');
SET @ddl := IF(@has_idx=0,
    'ALTER TABLE erp_finance_invoice ADD UNIQUE INDEX uk_invoice_no (tenant_id, invoice_no)',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 红字按原票查询的索引
SET @has_idx := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_finance_invoice' AND INDEX_NAME='idx_original_invoice_id');
SET @ddl := IF(@has_idx=0,
    'ALTER TABLE erp_finance_invoice ADD INDEX idx_original_invoice_id (original_invoice_id)',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 业务单据维度查询索引
SET @has_idx := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_finance_invoice' AND INDEX_NAME='idx_biz');
SET @ddl := IF(@has_idx=0,
    'ALTER TABLE erp_finance_invoice ADD INDEX idx_biz (biz_type, biz_id)',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 销售出库：已开票金额（只读回写列）
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_sale_out' AND COLUMN_NAME='invoice_price');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE erp_sale_out ADD COLUMN invoice_price DECIMAL(18,2) NOT NULL DEFAULT 0 COMMENT ''已开票金额（由发票回写，只读）''',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 采购入库：已开票金额（只读回写列）
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='erp_purchase_in' AND COLUMN_NAME='invoice_price');
SET @ddl := IF(@has_col=0,
    'ALTER TABLE erp_purchase_in ADD COLUMN invoice_price DECIMAL(18,2) NOT NULL DEFAULT 0 COMMENT ''已开票金额（由发票回写，只读）''',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
