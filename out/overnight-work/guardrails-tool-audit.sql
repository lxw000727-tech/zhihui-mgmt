-- 护栏一：AI 工具调用超限审计
-- 每次问答在工具调用超过上限时落一条（同一问答只落一次）
CREATE TABLE IF NOT EXISTS `ai_tool_call_audit` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '编号',
    `tenant_id`       BIGINT       NOT NULL COMMENT '租户编号',
    `trace_id`        VARCHAR(64)  NOT NULL COMMENT '问答标识（同一请求 traceId）',
    `user_id`         BIGINT       NOT NULL COMMENT '用户编号',
    `conversation_id` BIGINT       NULL COMMENT '会话编号',
    `question_id`     VARCHAR(64)  NOT NULL COMMENT '问答标识（与 trace_id 一致）',
    `tool_name`       VARCHAR(128) NOT NULL COMMENT '触发超限的工具名',
    `round_no`        INT          NOT NULL COMMENT '超限时的调用序号',
    `max_rounds`      INT          NOT NULL COMMENT '配置上限',
    `create_time`     DATETIME     NOT NULL COMMENT '发生时间',
    PRIMARY KEY (`id`),
    KEY `idx_tenant_time` (`tenant_id`, `create_time`),
    KEY `idx_trace` (`trace_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 工具调用超限审计';