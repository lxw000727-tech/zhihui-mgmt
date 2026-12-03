DROP TABLE IF EXISTS ai_api_key;
CREATE TABLE ai_api_key (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(255),
    api_key VARCHAR(255),
    platform VARCHAR(255),
    url VARCHAR(1024),
    status INT,
    creator VARCHAR(64),
    create_time DATETIME,
    updater VARCHAR(64),
    update_time DATETIME,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    tenant_id BIGINT NOT NULL DEFAULT 0
);
DROP TABLE IF EXISTS ai_tool_call_audit;
CREATE TABLE ai_tool_call_audit (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    trace_id VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    conversation_id BIGINT,
    question_id VARCHAR(64) NOT NULL,
    tool_name VARCHAR(128) NOT NULL,
    round_no INT NOT NULL,
    max_rounds INT NOT NULL,
    create_time DATETIME NOT NULL
);
