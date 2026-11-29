-- Isolated, MySQL-compatible schema for the direct shipment-service tests.
CREATE TABLE erp_sale_order (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, no VARCHAR(32), status INT,
    customer_id BIGINT, account_id BIGINT, sale_user_id BIGINT, order_time DATETIME,
    total_count DECIMAL(24, 6), total_price DECIMAL(24, 6), total_product_price DECIMAL(24, 6),
    total_tax_price DECIMAL(24, 6), discount_percent DECIMAL(24, 6), discount_price DECIMAL(24, 6),
    deposit_price DECIMAL(24, 6), file_url VARCHAR(512), remark VARCHAR(255),
    out_count DECIMAL(24, 6), return_count DECIMAL(24, 6), closed BOOLEAN, closed_time DATETIME,
    delivery_status INT DEFAULT 0, sign_status INT DEFAULT 0,
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE TABLE erp_sale_out (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, no VARCHAR(32), status INT,
    customer_id BIGINT, account_id BIGINT, sale_user_id BIGINT, out_time DATETIME,
    order_id BIGINT, order_no VARCHAR(32), batch_no INT,
    total_count DECIMAL(24, 6), total_price DECIMAL(24, 6), receipt_price DECIMAL(24, 6),
    delivery_method INT, sign_status INT DEFAULT 0, signed_time DATETIME,
    total_product_price DECIMAL(24, 6), total_tax_price DECIMAL(24, 6),
    discount_percent DECIMAL(24, 6), discount_price DECIMAL(24, 6), other_price DECIMAL(24, 6),
    file_url VARCHAR(512), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE TABLE erp_sale_out_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, out_id BIGINT, order_item_id BIGINT, warehouse_id BIGINT,
    product_id BIGINT, product_unit_id BIGINT, product_price DECIMAL(24, 6), count DECIMAL(24, 6),
    total_price DECIMAL(24, 6), tax_percent DECIMAL(24, 6), tax_price DECIMAL(24, 6), remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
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
CREATE TABLE erp_sale_shipment_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, shipment_id BIGINT NOT NULL, out_item_id BIGINT NOT NULL,
    order_item_id BIGINT, product_id BIGINT, product_unit_id BIGINT, warehouse_id BIGINT,
    count DECIMAL(18, 2) NOT NULL, signed_count DECIMAL(18, 2) NOT NULL DEFAULT 0,
    rejected_count DECIMAL(18, 2) NOT NULL DEFAULT 0, remark VARCHAR(255),
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE TABLE erp_sale_shipment_node (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, shipment_id BIGINT NOT NULL, shipment_no VARCHAR(32) NOT NULL,
    node_status INT NOT NULL, occur_time DATETIME NOT NULL, location VARCHAR(255), remark VARCHAR(255),
    source INT NOT NULL DEFAULT 1,
    creator VARCHAR(64), create_time DATETIME, updater VARCHAR(64), update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE
);
