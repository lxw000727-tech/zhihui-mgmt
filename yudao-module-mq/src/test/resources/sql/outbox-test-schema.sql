-- 阶段二第 1 部分：mq_outbox / mq_consumed_event 的 H2（MySQL 兼容）测试 schema。
-- 与 sql/mysql/upgrade/20261205_mq_outbox.sql 保持同构；差异仅：JSON→VARCHAR(4000)，Bit→BOOLEAN。
DROP TABLE IF EXISTS mq_outbox;
CREATE TABLE mq_outbox (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    biz_type VARCHAR(64) NOT NULL,
    biz_id VARCHAR(128) NOT NULL DEFAULT '',
    event_key VARCHAR(191) NOT NULL,
    exchange_name VARCHAR(128) NOT NULL,
    routing_key VARCHAR(128) NOT NULL,
    payload VARCHAR(4000) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    retry_count INT NOT NULL DEFAULT 0,
    next_retry_time DATETIME NOT NULL,
    last_error VARCHAR(512) DEFAULT NULL,
    sent_time DATETIME DEFAULT NULL,
    trace_id VARCHAR(64) NOT NULL DEFAULT '',
    tenant_id BIGINT NOT NULL DEFAULT 0,
    creator VARCHAR(64) DEFAULT NULL,
    create_time DATETIME DEFAULT NULL,
    updater VARCHAR(64) DEFAULT NULL,
    update_time DATETIME DEFAULT NULL,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uk_outbox_event_key UNIQUE (event_key)
);

DROP TABLE IF EXISTS mq_consumed_event;
CREATE TABLE mq_consumed_event (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_key VARCHAR(191) NOT NULL,
    consumer_group VARCHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PROCESSING',
    result VARCHAR(64) DEFAULT NULL,
    tenant_id BIGINT NOT NULL DEFAULT 0,
    creator VARCHAR(64) DEFAULT NULL,
    create_time DATETIME DEFAULT NULL,
    updater VARCHAR(64) DEFAULT NULL,
    update_time DATETIME DEFAULT NULL,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uk_consumed_event UNIQUE (event_key, consumer_group)
);