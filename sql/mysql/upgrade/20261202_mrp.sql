-- ============================================================
-- ERP MRP 运算 建表脚本（2026-12-02）
-- 配套：第④项 MRP 第一步+第二步（归集 → BOM 展开 → 净需求 → 建议）
-- 说明：
--  1) erp_mrp_run：一次 MRP 运算的批次头（单号 MRP 前缀、需求范围快照、状态）
--  2) erp_mrp_suggestion：建议行（请购/工单），保留毛需求/可用/在途/净需求四个计算快照，
--     suggest_count 为可改的建议量，biz_no 在转正式单后回填
--  3) 只新增本域两张表，不触碰任何既有表结构
-- 幂等性：CREATE TABLE IF NOT EXISTS；索引按 information_schema.STATISTICS 守卫
-- ============================================================

CREATE TABLE IF NOT EXISTS `erp_mrp_run` (
    `id`            bigint       NOT NULL AUTO_INCREMENT COMMENT '编号',
    `no`            varchar(32)  NOT NULL COMMENT '运算单号（MRP 前缀）',
    `status`        tinyint      NOT NULL DEFAULT 0 COMMENT '状态：0 已计算 1 已生成建议 2 已作废',
    `demand_scope`  varchar(255) NULL DEFAULT NULL COMMENT '需求范围快照（订单号列表）',
    `run_time`      datetime     NULL DEFAULT NULL COMMENT '运算时间',
    `remark`        varchar(255) NULL DEFAULT NULL COMMENT '备注',
    `creator`       varchar(64)  NULL DEFAULT '' COMMENT '创建者',
    `create_time`   datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`       varchar(64)  NULL DEFAULT '' COMMENT '更新者',
    `update_time`   datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`       bit(1)       NOT NULL DEFAULT b'0' COMMENT '是否删除',
    `tenant_id`     bigint       NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (`id`),
    KEY `idx_no` (`no`)
) ENGINE = InnoDB COMMENT = 'ERP MRP 运算批次';

CREATE TABLE IF NOT EXISTS `erp_mrp_suggestion` (
    `id`              bigint        NOT NULL AUTO_INCREMENT COMMENT '编号',
    `run_id`          bigint        NOT NULL COMMENT '所属运算批次编号',
    `suggestion_type` tinyint       NOT NULL COMMENT '建议类型：1 请购 2 工单',
    `product_id`      bigint        NULL DEFAULT NULL COMMENT 'ERP 产品编号（物料未映射到 ERP 产品时为空）',
    `item_code`       varchar(64)   NULL DEFAULT NULL COMMENT '物料编码（与 erp_product.bar_code / mes_md_item.code 对齐）',
    `gross_count`     decimal(18,2) NULL DEFAULT NULL COMMENT '毛需求（计算快照）',
    `stock_available` decimal(18,2) NULL DEFAULT NULL COMMENT '可用量（库存 - 预留，计算快照）',
    `transit_count`   decimal(18,2) NULL DEFAULT NULL COMMENT '采购在途（计算快照）',
    `net_count`       decimal(18,2) NULL DEFAULT NULL COMMENT '净需求（计算快照）',
    `suggest_count`   decimal(18,2) NULL DEFAULT NULL COMMENT '建议量（默认=净需求，可改）',
    `source_order_nos` varchar(512) NULL DEFAULT NULL COMMENT '需求来源订单号（逗号分隔）',
    `status`          tinyint       NOT NULL DEFAULT 0 COMMENT '状态：0 待确认 1 已转正式单 2 已作废',
    `biz_no`          varchar(32)   NULL DEFAULT NULL COMMENT '转出的正式单号',
    `creator`         varchar(64)   NULL DEFAULT '' COMMENT '创建者',
    `create_time`     datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`         varchar(64)   NULL DEFAULT '' COMMENT '更新者',
    `update_time`     datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`         bit(1)        NOT NULL DEFAULT b'0' COMMENT '是否删除',
    `tenant_id`       bigint        NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (`id`),
    KEY `idx_run_id` (`run_id`)
) ENGINE = InnoDB COMMENT = 'ERP MRP 建议';
