-- ============================================================
-- 拓普发运管理改造 升级脚本（2026-11-29 v2）规格书第⑨项（以本版提示词字段表为准）
-- 三单分工：发货通知单管仓内指令、销售出库单管库存与应收、发运单管运输与签收
-- 说明：
--  1) 新建 erp_sale_shipment / erp_sale_shipment_items / erp_sale_shipment_node
--     发运单 status：0待装车/1已装车待发运/2在途/3已完成/4已取消（自提单不经历2）
--     节点 node_status：0待发运/1已装车/2已发运运输中/3已到达/4已签收/5部分签收/6拒收
--  2) erp_sale_out 加 delivery_method/sign_status/signed_time；erp_sale_order 加 sign_status
--     （只加签收线，严禁动 delivery_status 口径；出库单严禁加承运商/运单号/车牌字段）
--  3) 四个字典：erp_delivery_method / erp_freight_bear_type / erp_sale_sign_status / erp_shipment_node_status
-- 幂等性：字典为条件插入；DDL 请勿重复执行
-- ============================================================

-- 1. 发运单头表
CREATE TABLE `erp_sale_shipment` (
    `id`                 bigint        NOT NULL AUTO_INCREMENT COMMENT '编号',
    `no`                 varchar(32)   NOT NULL COMMENT '发运单号（服务端生成，前缀FY）',
    `out_id`             bigint        NOT NULL COMMENT '销售出库单编号（关联 erp_sale_out.id）',
    `out_no`             varchar(32)   DEFAULT NULL COMMENT '出库单号快照',
    `order_id`           bigint        DEFAULT NULL COMMENT '销售订单编号',
    `order_no`           varchar(32)   DEFAULT NULL COMMENT '销售订单号快照',
    `batch_no`           int           DEFAULT NULL COMMENT '所属出库单批次快照',
    `notice_code`        varchar(64)   DEFAULT NULL COMMENT '发货通知单编码快照（只存编码不建外键）',
    `customer_id`        bigint        DEFAULT NULL COMMENT '客户编号',
    `delivery_method`    tinyint       NOT NULL COMMENT '配送方式：1厂家配送自有车/2第三方物流托运/3送中转仓VMI/4客户自提',
    `carrier_name`       varchar(128)  DEFAULT NULL COMMENT '承运商（方式2必填；方式1可填自有车队名）',
    `carrier_id`         bigint        DEFAULT NULL COMMENT '承运商编号（预留）',
    `vehicle_plate`      varchar(16)   DEFAULT NULL COMMENT '车牌（方式1必填，方式4为提货车牌）',
    `driver_name`        varchar(64)   DEFAULT NULL COMMENT '司机姓名（方式1必填）',
    `driver_phone`       varchar(32)   DEFAULT NULL COMMENT '司机电话（方式1必填）',
    `waybill_no`         varchar(64)   DEFAULT NULL COMMENT '运单号（方式2用，允许发运时为空事后补录）',
    `pickup_person`      varchar(64)   DEFAULT NULL COMMENT '提货人（方式4必填）',
    `pickup_phone`       varchar(32)   DEFAULT NULL COMMENT '提货人电话（方式4必填，身份证号不落库）',
    `dest_warehouse_id`  bigint        DEFAULT NULL COMMENT '中转仓编号（方式3必填，关联 erp_warehouse.id）',
    `consignee_name`     varchar(64)   DEFAULT NULL COMMENT '收货人快照（默认带入发货通知单 recipientName，落库后不随源变更）',
    `consignee_telephone` varchar(32)  DEFAULT NULL COMMENT '收货人电话快照',
    `consignee_address`  varchar(255)  DEFAULT NULL COMMENT '收货地址快照',
    `total_count`        decimal(18,2) DEFAULT NULL COMMENT '发运总数量（服务端按明细汇总）',
    `load_time`          datetime      DEFAULT NULL COMMENT '装车时间',
    `ship_time`          datetime      DEFAULT NULL COMMENT '发运时间',
    `sign_time`          datetime      DEFAULT NULL COMMENT '签收时间',
    `sign_person`        varchar(64)   DEFAULT NULL COMMENT '签收人',
    `sign_result`        tinyint       NOT NULL DEFAULT 0 COMMENT '签收结果：0未签收/1全部签收/2部分签收/3拒收',
    `status`             tinyint       NOT NULL DEFAULT 0 COMMENT '发运状态：0待装车/1已装车待发运/2在途/3已完成/4已取消（自提单不经历2）',
    `freight_amount`     decimal(18,2) DEFAULT NULL COMMENT '运费金额（仅登记）',
    `freight_bear_type`  tinyint       DEFAULT NULL COMMENT '运费承担方：1厂家承担/2厂家代垫客户承担/3客户到付',
    `freight_payment_no` varchar(32)   DEFAULT NULL COMMENT '运费付款单号（仅预留登记，本期不自动生成付款单）',
    `freight_receipt_no` varchar(32)   DEFAULT NULL COMMENT '运费收款单号（仅预留登记，本期不自动生成收款单）',
    `return_no`          varchar(32)   DEFAULT NULL COMMENT '拒收后人工回填的退货单号（仅追溯，发运单不自动生成退货单）',
    `file_url`           varchar(512)  DEFAULT NULL COMMENT '附件地址',
    `remark`             varchar(255)  DEFAULT NULL COMMENT '备注',
    `current_node`       tinyint       DEFAULT NULL COMMENT '当前运输节点（节点登记后回写，取occur_time最大、并列取id最大）',
    `current_node_time`  datetime      DEFAULT NULL COMMENT '当前运输节点时间',
    `creator`            varchar(64)   DEFAULT '' COMMENT '创建者',
    `create_time`        datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`            varchar(64)   DEFAULT '' COMMENT '更新者',
    `update_time`        datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`            bit(1)        NOT NULL DEFAULT b'0' COMMENT '是否删除',
    `tenant_id`          bigint        NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (`id`),
    KEY `idx_out_id` (`out_id`),
    KEY `idx_order_id` (`order_id`),
    KEY `idx_waybill_no` (`waybill_no`),
    KEY `idx_status_method` (`status`, `delivery_method`),
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE = InnoDB COMMENT 'ERP 销售发运单';

-- 2. 发运单明细表
CREATE TABLE `erp_sale_shipment_items` (
    `id`             bigint        NOT NULL AUTO_INCREMENT COMMENT '编号',
    `shipment_id`    bigint        NOT NULL COMMENT '发运单编号（关联 erp_sale_shipment.id）',
    `out_item_id`    bigint        NOT NULL COMMENT '销售出库单行编号（关联 erp_sale_out_items.id，数量守恒按此聚合）',
    `order_item_id`  bigint        DEFAULT NULL COMMENT '销售订单行编号（冗余）',
    `product_id`     bigint        DEFAULT NULL COMMENT '产品编号（冗余）',
    `product_unit_id` bigint       DEFAULT NULL COMMENT '产品单位编号（冗余）',
    `warehouse_id`   bigint        DEFAULT NULL COMMENT '仓库编号（取自出库明细行）',
    `count`          decimal(18,2) NOT NULL COMMENT '本次发运数量',
    `signed_count`   decimal(18,2) NOT NULL DEFAULT 0.0000 COMMENT '已签收数量',
    `rejected_count` decimal(18,2) NOT NULL DEFAULT 0.0000 COMMENT '拒收/少货数量（签收完成时 signed+rejected 必须=count）',
    `remark`         varchar(255)  DEFAULT NULL COMMENT '备注（差额强制归类时写明少货/拒收原因）',
    `creator`        varchar(64)   DEFAULT '' COMMENT '创建者',
    `create_time`    datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`        varchar(64)   DEFAULT '' COMMENT '更新者',
    `update_time`    datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`        bit(1)        NOT NULL DEFAULT b'0' COMMENT '是否删除',
    `tenant_id`      bigint        NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (`id`),
    KEY `idx_shipment_id` (`shipment_id`),
    KEY `idx_out_item_id` (`out_item_id`),
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE = InnoDB COMMENT 'ERP 销售发运单明细';

-- 3. 运输节点表（9.9 运输节点跟踪）
CREATE TABLE `erp_sale_shipment_node` (
    `id`           bigint       NOT NULL AUTO_INCREMENT COMMENT '编号',
    `shipment_id`  bigint       NOT NULL COMMENT '发运单编号（关联 erp_sale_shipment.id）',
    `shipment_no`  varchar(32)  NOT NULL COMMENT '发运单号快照',
    `node_status`  tinyint      NOT NULL COMMENT '节点状态：0待发运/1已装车/2已发运运输中/3已到达/4已签收/5部分签收/6拒收',
    `occur_time`   datetime     NOT NULL COMMENT '节点发生时间（不得晚于当前时间、不得早于上一节点）',
    `location`     varchar(255) DEFAULT NULL COMMENT '地点文本',
    `remark`       varchar(255) DEFAULT NULL COMMENT '备注（异常节点必填原因）',
    `source`       tinyint      NOT NULL DEFAULT 1 COMMENT '来源：1手工登记/2系统自动/3物流API同步（本期只用1和2，禁止调用任何外部物流API）',
    `creator`      varchar(64)  DEFAULT '' COMMENT '创建者',
    `create_time`  datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`      varchar(64)  DEFAULT '' COMMENT '更新者',
    `update_time`  datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`      bit(1)       NOT NULL DEFAULT b'0' COMMENT '是否删除',
    `tenant_id`    bigint       NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (`id`),
    KEY `idx_shipment_id` (`shipment_id`),
    KEY `idx_shipment_no` (`shipment_no`),
    KEY `idx_shipment_id_occur_time` (`shipment_id`, `occur_time`),
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE = InnoDB COMMENT 'ERP 发运运输节点';

-- 4. 出库单加列：配送方式 + 签收线（严禁加承运商/运单号/车牌字段；不动 delivery_status 口径）
ALTER TABLE `erp_sale_out`
    ADD COLUMN `delivery_method` tinyint  DEFAULT NULL COMMENT '配送方式：1厂家配送自有车/2第三方物流托运/3送中转仓VMI/4客户自提（仅作默认值与列表筛选，一单拆多发运单方式不同时以发运单为准）' AFTER `receipt_price`,
    ADD COLUMN `sign_status`     tinyint  NOT NULL DEFAULT 0 COMMENT '签收状态：0未签收/1已签收/2部分签收/3含拒收（发运单聚合回写）' AFTER `delivery_method`,
    ADD COLUMN `signed_time`     datetime DEFAULT NULL COMMENT '全部签收完成时间' AFTER `sign_status`;

-- 5. 销售订单加列：签收状态（与 delivery_status 平行、互不改写）
ALTER TABLE `erp_sale_order`
    ADD COLUMN `sign_status` tinyint NOT NULL DEFAULT 0 COMMENT '签收状态：0未签收/1已签收/2部分签收/3含拒收（出库单聚合回写）' AFTER `delivery_status`;

-- 6.1 字典：配送方式
INSERT INTO system_dict_type (name, type, status, remark, creator, create_time, updater, update_time, deleted)
SELECT 'ERP配送方式', 'erp_delivery_method', 0, '', 'admin', NOW(), 'admin', NOW(), 0
WHERE NOT EXISTS (SELECT 1 FROM system_dict_type WHERE type = 'erp_delivery_method' AND deleted = 0);
INSERT INTO system_dict_data (sort, label, value, dict_type, status, color_type, css_class, remark, creator, create_time, updater, update_time, deleted)
SELECT t.sort, t.label, t.value, 'erp_delivery_method', 0, t.color, '', '', 'admin', NOW(), 'admin', NOW(), 0
FROM (
    SELECT 1 AS sort, '厂家配送自有车' AS label, '1' AS value, 'primary' AS color UNION ALL
    SELECT 2, '第三方物流托运', '2', 'warning' UNION ALL
    SELECT 3, '送中转仓VMI',   '3', 'success' UNION ALL
    SELECT 4, '客户自提',      '4', 'info'
) t
WHERE NOT EXISTS (SELECT 1 FROM system_dict_data WHERE dict_type = 'erp_delivery_method' AND value = t.value AND deleted = 0);

-- 6.2 字典：运费承担方
INSERT INTO system_dict_type (name, type, status, remark, creator, create_time, updater, update_time, deleted)
SELECT 'ERP运费承担方', 'erp_freight_bear_type', 0, '', 'admin', NOW(), 'admin', NOW(), 0
WHERE NOT EXISTS (SELECT 1 FROM system_dict_type WHERE type = 'erp_freight_bear_type' AND deleted = 0);
INSERT INTO system_dict_data (sort, label, value, dict_type, status, color_type, css_class, remark, creator, create_time, updater, update_time, deleted)
SELECT t.sort, t.label, t.value, 'erp_freight_bear_type', 0, t.color, '', '', 'admin', NOW(), 'admin', NOW(), 0
FROM (
    SELECT 1 AS sort, '厂家承担'           AS label, '1' AS value, 'primary' AS color UNION ALL
    SELECT 2, '厂家代垫客户承担', '2', 'warning' UNION ALL
    SELECT 3, '客户到付',         '3', 'info'
) t
WHERE NOT EXISTS (SELECT 1 FROM system_dict_data WHERE dict_type = 'erp_freight_bear_type' AND value = t.value AND deleted = 0);

-- 6.3 字典：签收状态
INSERT INTO system_dict_type (name, type, status, remark, creator, create_time, updater, update_time, deleted)
SELECT 'ERP签收状态', 'erp_sale_sign_status', 0, '', 'admin', NOW(), 'admin', NOW(), 0
WHERE NOT EXISTS (SELECT 1 FROM system_dict_type WHERE type = 'erp_sale_sign_status' AND deleted = 0);
INSERT INTO system_dict_data (sort, label, value, dict_type, status, color_type, css_class, remark, creator, create_time, updater, update_time, deleted)
SELECT t.sort, t.label, t.value, 'erp_sale_sign_status', 0, t.color, '', '', 'admin', NOW(), 'admin', NOW(), 0
FROM (
    SELECT 1 AS sort, '未签收'   AS label, '0' AS value, 'info' AS color UNION ALL
    SELECT 2, '已签收',   '1', 'success' UNION ALL
    SELECT 3, '部分签收', '2', 'warning' UNION ALL
    SELECT 4, '含拒收',   '3', 'danger'
) t
WHERE NOT EXISTS (SELECT 1 FROM system_dict_data WHERE dict_type = 'erp_sale_sign_status' AND value = t.value AND deleted = 0);

-- 6.4 字典：运输节点状态
INSERT INTO system_dict_type (name, type, status, remark, creator, create_time, updater, update_time, deleted)
SELECT 'ERP发运节点状态', 'erp_shipment_node_status', 0, '', 'admin', NOW(), 'admin', NOW(), 0
WHERE NOT EXISTS (SELECT 1 FROM system_dict_type WHERE type = 'erp_shipment_node_status' AND deleted = 0);
INSERT INTO system_dict_data (sort, label, value, dict_type, status, color_type, css_class, remark, creator, create_time, updater, update_time, deleted)
SELECT t.sort, t.label, t.value, 'erp_shipment_node_status', 0, t.color, '', '', 'admin', NOW(), 'admin', NOW(), 0
FROM (
    SELECT 1 AS sort, '待发运'         AS label, '0' AS value, 'info' AS color UNION ALL
    SELECT 2, '已装车',         '1', 'primary' UNION ALL
    SELECT 3, '已发运运输中',   '2', 'warning' UNION ALL
    SELECT 4, '已到达',         '3', 'primary' UNION ALL
    SELECT 5, '已签收',         '4', 'success' UNION ALL
    SELECT 6, '部分签收',       '5', 'warning' UNION ALL
    SELECT 7, '拒收',           '6', 'danger'
) t
WHERE NOT EXISTS (SELECT 1 FROM system_dict_data WHERE dict_type = 'erp_shipment_node_status' AND value = t.value AND deleted = 0);
