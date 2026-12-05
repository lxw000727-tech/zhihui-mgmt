-- Isolated, MySQL-compatible schema for the direct shipment-service tests.
-- 批 A1：同一 JVM 内会先后出现两个测试上下文（纯 BaseDbUnitTest 与 @Import 的 ErpSaleShipmentDatabaseTest），
-- H2 库 DB_CLOSE_DELAY=-1 跨上下文存活，故每张表先 DROP 再建，保证脚本可重复执行且每个上下文从全新 schema 起步。
DROP TABLE IF EXISTS erp_sale_order;
CREATE TABLE erp_sale_order (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, no VARCHAR(32), status INT,
    customer_id BIGINT, account_id BIGINT, sale_user_id BIGINT, order_time DATETIME,
    total_count DECIMAL(24, 6), total_price DECIMAL(24, 6), total_product_price DECIMAL(24, 6),
    total_tax_price DECIMAL(24, 6), discount_percent DECIMAL(24, 6), discount_price DECIMAL(24, 6),
    deposit_price DECIMAL(24, 6), file_url VARCHAR(512), remark VARCHAR(255),
    out_count DECIMAL(24, 6), return_count DECIMAL(24, 6), closed BOOLEAN, closed_time DATETIME,
    delivery_status INT DEFAULT 0, sign_status INT DEFAULT 0, ai_draft BOOLEAN DEFAULT FALSE,
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_sale_out;
CREATE TABLE erp_sale_out (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, no VARCHAR(32), status INT,
    customer_id BIGINT, account_id BIGINT, sale_user_id BIGINT, out_time DATETIME,
    order_id BIGINT, order_no VARCHAR(32), batch_no INT,
    total_count DECIMAL(24, 6), total_price DECIMAL(24, 6), receipt_price DECIMAL(24, 6),
    invoice_price DECIMAL(24, 6) DEFAULT 0,
    delivery_method INT, sign_status INT DEFAULT 0, signed_time DATETIME,
    total_product_price DECIMAL(24, 6), total_tax_price DECIMAL(24, 6),
    discount_percent DECIMAL(24, 6), discount_price DECIMAL(24, 6), other_price DECIMAL(24, 6),
    file_url VARCHAR(512), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_sale_out_items;
CREATE TABLE erp_sale_out_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, out_id BIGINT, order_item_id BIGINT, warehouse_id BIGINT,
    product_id BIGINT, product_unit_id BIGINT, product_price DECIMAL(24, 6), count DECIMAL(24, 6),
    total_price DECIMAL(24, 6), tax_percent DECIMAL(24, 6), tax_price DECIMAL(24, 6), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
-- 阶段二第 5 部分：H2 里补列（MySQL 用 ALTER 脚本）
ALTER TABLE erp_sale_out ADD COLUMN IF NOT EXISTS reserved_released TINYINT NOT NULL DEFAULT 0;
ALTER TABLE erp_sale_out ADD COLUMN IF NOT EXISTS tenant_id BIGINT NOT NULL DEFAULT 1;
ALTER TABLE erp_sale_order ADD COLUMN IF NOT EXISTS tenant_id BIGINT NOT NULL DEFAULT 1;
DROP TABLE IF EXISTS erp_sale_shipment;
CREATE TABLE erp_sale_shipment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, no VARCHAR(32) NOT NULL, out_id BIGINT NOT NULL,
    out_no VARCHAR(32), order_id BIGINT, order_no VARCHAR(32), batch_no INT, notice_code VARCHAR(64),
    customer_id BIGINT, delivery_method INT NOT NULL, carrier_name VARCHAR(128), carrier_id BIGINT,
    vehicle_plate VARCHAR(16), driver_name VARCHAR(64), driver_phone VARCHAR(32), waybill_no VARCHAR(64),
    pickup_person VARCHAR(64), pickup_phone VARCHAR(32), dest_warehouse_id BIGINT,
    consignee_name VARCHAR(64), consignee_telephone VARCHAR(32), consignee_address VARCHAR(255),
    total_count DECIMAL(18, 2), load_time DATETIME, ship_time DATETIME, sign_time DATETIME,
    sign_person VARCHAR(64), sign_result INT NOT NULL DEFAULT 0, status INT NOT NULL DEFAULT 0,
    freight_amount DECIMAL(18, 2), freight_bear_type INT, freight_payment_no VARCHAR(32),
    freight_receipt_no VARCHAR(32), return_no VARCHAR(32), file_url VARCHAR(512), remark VARCHAR(255),
    current_node INT, current_node_time DATETIME,
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_sale_shipment_items;
CREATE TABLE erp_sale_shipment_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, shipment_id BIGINT NOT NULL, out_item_id BIGINT NOT NULL,
    order_item_id BIGINT, product_id BIGINT, product_unit_id BIGINT, warehouse_id BIGINT,
    count DECIMAL(18, 2) NOT NULL, signed_count DECIMAL(18, 2) NOT NULL DEFAULT 0,
    rejected_count DECIMAL(18, 2) NOT NULL DEFAULT 0, remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_sale_shipment_node;
CREATE TABLE erp_sale_shipment_node (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, shipment_id BIGINT NOT NULL, shipment_no VARCHAR(32) NOT NULL,
    node_status INT NOT NULL, occur_time DATETIME NOT NULL, location VARCHAR(255), remark VARCHAR(255),
    source INT NOT NULL DEFAULT 1,
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);

-- ============================================================================
-- 批 A1 检索区配套（test only，可重复执行）：销售订单 keyword 的客户名称、采购订单 keyword 的供应商名称需联表
-- ============================================================================
DROP TABLE IF EXISTS erp_customer;
CREATE TABLE erp_customer (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE, tenant_id BIGINT NOT NULL DEFAULT 0
);
DROP TABLE IF EXISTS erp_supplier;
CREATE TABLE erp_supplier (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE, tenant_id BIGINT NOT NULL DEFAULT 0
);
DROP TABLE IF EXISTS erp_purchase_order;
CREATE TABLE erp_purchase_order (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, no VARCHAR(32), status INT,
    supplier_id BIGINT, account_id BIGINT, order_time DATETIME,
    total_count DECIMAL(24, 6), total_price DECIMAL(24, 6), total_product_price DECIMAL(24, 6),
    total_tax_price DECIMAL(24, 6), discount_percent DECIMAL(24, 6), discount_price DECIMAL(24, 6),
    deposit_price DECIMAL(24, 6), file_url VARCHAR(512), remark VARCHAR(255),
    in_count DECIMAL(24, 6), return_count DECIMAL(24, 6),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);

-- D 期第一章：退款收口预览占用口径测试所需表（退货单 / 退款单），风格与上表一致
DROP TABLE IF EXISTS erp_sale_return;
CREATE TABLE erp_sale_return (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, no VARCHAR(32) NOT NULL, status INT,
    customer_id BIGINT, account_id BIGINT, sale_user_id BIGINT, return_time DATETIME,
    order_id BIGINT, order_no VARCHAR(32),
    total_count DECIMAL(24, 6), total_price DECIMAL(24, 6), refund_price DECIMAL(24, 6),
    total_product_price DECIMAL(24, 6), total_tax_price DECIMAL(24, 6), discount_percent DECIMAL(24, 6),
    discount_price DECIMAL(24, 6), other_price DECIMAL(24, 6),
    after_sale_type INT DEFAULT 1, goods_finished BOOLEAN DEFAULT FALSE,
    refund_finished BOOLEAN DEFAULT FALSE, closed BOOLEAN DEFAULT FALSE, closed_time DATETIME,
    refund_confirm_user_id BIGINT, refund_confirm_time DATETIME, refund_confirm_remark VARCHAR(255),
    file_url VARCHAR(512), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_sale_refund;
CREATE TABLE erp_sale_refund (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, no VARCHAR(32) NOT NULL, return_id BIGINT, refund_type INT NOT NULL DEFAULT 1, reason VARCHAR(255), after_sale_id BIGINT,
    return_no VARCHAR(32), order_id BIGINT, order_no VARCHAR(32), customer_id BIGINT, account_id BIGINT,
    refund_price DECIMAL(24, 6) NOT NULL, status INT NOT NULL DEFAULT 0, fail_reason VARCHAR(512),
    receipt_id BIGINT, refund_time DATETIME, invoice_red_flag INT NOT NULL DEFAULT 0, remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);

-- D 期第二章：采购在途（订单行 in_count 回写 + 聚合口径）测试表
DROP TABLE IF EXISTS erp_purchase_order_items;
CREATE TABLE erp_purchase_order_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, order_id BIGINT, product_id BIGINT, product_unit_id BIGINT,
    product_price DECIMAL(24, 6), count DECIMAL(24, 6), total_price DECIMAL(24, 6),
    tax_percent DECIMAL(24, 6), tax_price DECIMAL(24, 6), remark VARCHAR(255),
    in_count DECIMAL(24, 6), return_count DECIMAL(24, 6),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_purchase_in;
CREATE TABLE erp_purchase_in (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, no VARCHAR(32), status INT,
    supplier_id BIGINT, account_id BIGINT, order_id BIGINT, order_no VARCHAR(32), in_time DATETIME,
    total_count DECIMAL(24, 6), total_price DECIMAL(24, 6), total_product_price DECIMAL(24, 6),
    total_tax_price DECIMAL(24, 6), discount_percent DECIMAL(24, 6), discount_price DECIMAL(24, 6),
    other_price DECIMAL(24, 6), payment_price DECIMAL(24, 6),
    invoice_price DECIMAL(24, 6) DEFAULT 0,
    file_url VARCHAR(512), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_purchase_in_items;
CREATE TABLE erp_purchase_in_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, in_id BIGINT, order_item_id BIGINT, warehouse_id BIGINT,
    product_id BIGINT, product_unit_id BIGINT, product_price DECIMAL(24, 6), count DECIMAL(24, 6),
    total_price DECIMAL(24, 6), tax_percent DECIMAL(24, 6), tax_price DECIMAL(24, 6), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);

-- L116：退货详情接口会查退货行，补 erp_sale_return_items（列与生产表一致，风格同上）
DROP TABLE IF EXISTS erp_sale_return_items;
CREATE TABLE erp_sale_return_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, return_id BIGINT, order_item_id BIGINT, warehouse_id BIGINT,
    product_id BIGINT, product_unit_id BIGINT, product_price DECIMAL(24, 6), count DECIMAL(24, 6),
    total_price DECIMAL(24, 6), tax_percent DECIMAL(24, 6), tax_price DECIMAL(24, 6), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);


-- L150/L151：退货超退并发加固测试所需表（销售订单行 / 采购退货单与明细）
DROP TABLE IF EXISTS erp_sale_order_items;
CREATE TABLE erp_sale_order_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, order_id BIGINT, source_item_id BIGINT,
    product_id BIGINT, product_unit_id BIGINT, product_price DECIMAL(24, 6), count DECIMAL(24, 6),
    total_price DECIMAL(24, 6), tax_percent DECIMAL(24, 6), tax_price DECIMAL(24, 6), remark VARCHAR(255),
    out_count DECIMAL(24, 6), return_count DECIMAL(24, 6),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_purchase_return;
CREATE TABLE erp_purchase_return (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, no VARCHAR(32) NOT NULL, status INT,
    supplier_id BIGINT, account_id BIGINT, return_time DATETIME, order_id BIGINT, order_no VARCHAR(32),
    total_count DECIMAL(24, 6), total_price DECIMAL(24, 6), refund_price DECIMAL(24, 6),
    total_product_price DECIMAL(24, 6), total_tax_price DECIMAL(24, 6), discount_percent DECIMAL(24, 6),
    discount_price DECIMAL(24, 6), other_price DECIMAL(24, 6), file_url VARCHAR(512), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_purchase_return_items;
CREATE TABLE erp_purchase_return_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, return_id BIGINT, order_item_id BIGINT, warehouse_id BIGINT,
    product_id BIGINT, product_unit_id BIGINT, product_price DECIMAL(24, 6), count DECIMAL(24, 6),
    total_price DECIMAL(24, 6), tax_percent DECIMAL(24, 6), tax_price DECIMAL(24, 6), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);

-- L162/L163：收付款聚合回写与开票并发测试所需表（列与生产表一致，风格同上）
DROP TABLE IF EXISTS erp_finance_receipt;
CREATE TABLE erp_finance_receipt (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, no VARCHAR(32), status INT,
    receipt_time DATETIME, finance_user_id BIGINT, customer_id BIGINT, account_id BIGINT,
    total_price DECIMAL(24, 6), discount_price DECIMAL(24, 6), receipt_price DECIMAL(24, 6),
    remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_finance_receipt_item;
CREATE TABLE erp_finance_receipt_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, receipt_id BIGINT, biz_type INT, biz_id BIGINT,
    biz_no VARCHAR(32), total_price DECIMAL(24, 6), receipted_price DECIMAL(24, 6),
    receipt_price DECIMAL(24, 6), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_finance_payment;
CREATE TABLE erp_finance_payment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, no VARCHAR(32), status INT,
    payment_time DATETIME, finance_user_id BIGINT, supplier_id BIGINT, account_id BIGINT,
    total_price DECIMAL(24, 6), discount_price DECIMAL(24, 6), payment_price DECIMAL(24, 6),
    remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_finance_payment_item;
CREATE TABLE erp_finance_payment_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, payment_id BIGINT, biz_type INT, biz_id BIGINT,
    biz_no VARCHAR(32), total_price DECIMAL(24, 6), paid_price DECIMAL(24, 6),
    payment_price DECIMAL(24, 6), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_finance_invoice;
CREATE TABLE erp_finance_invoice (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, invoice_type INT, invoice_no VARCHAR(64),
    invoice_code VARCHAR(64), issue_date DATE, biz_type INT, biz_id BIGINT, biz_no VARCHAR(32),
    order_id BIGINT, order_no VARCHAR(32), party_id BIGINT, party_name VARCHAR(255),
    amount_without_tax DECIMAL(24, 6), tax_amount DECIMAL(24, 6), total_amount DECIMAL(24, 6),
    is_red INT DEFAULT 0, original_invoice_id BIGINT, refund_id BIGINT, refund_no VARCHAR(32),
    status INT DEFAULT 0, file_url VARCHAR(512), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
DROP TABLE IF EXISTS erp_shipment_notify;
CREATE TABLE erp_shipment_notify (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    shipment_id BIGINT NOT NULL, shipment_no VARCHAR(32), order_id BIGINT, order_no VARCHAR(32),
    node_type VARCHAR(16) NOT NULL, node_time DATETIME,
    title VARCHAR(128) NOT NULL, content VARCHAR(512) NOT NULL,
    receiver_id BIGINT NOT NULL, read_status BOOLEAN NOT NULL DEFAULT FALSE, read_time DATETIME,
    event_key VARCHAR(191) NOT NULL, tenant_id BIGINT NOT NULL DEFAULT 0,
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uk_shipment_notify_event_receiver UNIQUE (event_key, receiver_id)
);
DROP TABLE IF EXISTS erp_sale_order_import_task;
CREATE TABLE erp_sale_order_import_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    file_name VARCHAR(255), file_hash VARCHAR(64) NOT NULL, operator_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'TODO', total_rows INT DEFAULT 0,
    success_rows INT DEFAULT 0, failed_rows INT DEFAULT 0, error_msg VARCHAR(512),
    tenant_id BIGINT NOT NULL DEFAULT 0,
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uk_import_task_hash_operator UNIQUE (tenant_id, file_hash, operator_id)
);
DROP TABLE IF EXISTS erp_sale_order_import_row;
CREATE TABLE erp_sale_order_import_row (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id BIGINT NOT NULL, row_no INT NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'TODO',
    customer_name VARCHAR(255), product_name VARCHAR(255), quantity VARCHAR(64), price VARCHAR(64),
    order_id BIGINT, error_code INT, error_msg VARCHAR(512),
    tenant_id BIGINT NOT NULL DEFAULT 0,
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);

DROP TABLE IF EXISTS erp_stock_reservation_release;
CREATE TABLE erp_stock_reservation_release (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    sale_out_id BIGINT NOT NULL, sale_out_no VARCHAR(32), order_id BIGINT,
    product_id BIGINT NOT NULL, warehouse_id BIGINT NOT NULL, release_count DECIMAL(24,6) NOT NULL,
    reason VARCHAR(64) NOT NULL DEFAULT 'TIMEOUT', tenant_id BIGINT NOT NULL DEFAULT 0,
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
