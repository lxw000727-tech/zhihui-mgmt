-- AI 起草销售订单：草稿表（本批唯一新增表）
CREATE TABLE IF NOT EXISTS `ai_sale_order_draft` (
    `id`                 BIGINT       NOT NULL AUTO_INCREMENT COMMENT '草稿编号',
    `tenant_id`          BIGINT       NOT NULL DEFAULT 0 COMMENT '租户编号',
    `user_id`            BIGINT       NOT NULL COMMENT '起草人',
    `conversation_id`    BIGINT       NULL COMMENT '来源会话（可为空）',
    `source_text`        TEXT         NOT NULL COMMENT '原始自然语言输入全文',
    `draft_json`         TEXT         NOT NULL COMMENT 'AI 草稿快照（客户/产品行/备注）',
    `ai_draft_flag`      TINYINT      NOT NULL DEFAULT 1 COMMENT 'AI 起草标记：1 是',
    `status`             TINYINT      NOT NULL DEFAULT 0 COMMENT '0 草稿 / 1 已提交',
    `submitted_order_id` BIGINT       NULL COMMENT '提交后正式销售订单编号',
    `submit_diff`        TEXT         NULL COMMENT '人工修改 diff（JSON 数组）',
    `creator`            VARCHAR(64)  DEFAULT '' COMMENT '创建者',
    `create_time`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater`            VARCHAR(64)  DEFAULT '' COMMENT '更新者',
    `update_time`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`            BIT(1)       NOT NULL DEFAULT b'0' COMMENT '是否删除',
    PRIMARY KEY (`id`),
    KEY `idx_tenant_user_status` (`tenant_id`, `user_id`, `status`),
    KEY `idx_submitted_order` (`submitted_order_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = 'AI 起草销售订单草稿';