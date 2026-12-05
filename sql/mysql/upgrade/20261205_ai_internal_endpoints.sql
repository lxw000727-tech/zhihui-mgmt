-- 阶段三第 9 部分（方案 A）：内部端点审计区分 backend 与 run_mode。可重跑。
SET @c1 = (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_chat_observability' AND COLUMN_NAME = 'backend');
SET @s1 = IF(@c1 = 0,
    'ALTER TABLE ai_chat_observability ADD COLUMN backend VARCHAR(16) NOT NULL DEFAULT ''java'' COMMENT ''调用后端：java/python''',
    'SELECT 1');
PREPARE st1 FROM @s1; EXECUTE st1; DEALLOCATE PREPARE st1;

SET @c2 = (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_chat_observability' AND COLUMN_NAME = 'run_mode');
SET @s2 = IF(@c2 = 0,
    'ALTER TABLE ai_chat_observability ADD COLUMN run_mode VARCHAR(16) NOT NULL DEFAULT ''live'' COMMENT ''运行模式：live/shadow；shadow 不进正式统计''',
    'SELECT 1');
PREPARE st2 FROM @s2; EXECUTE st2; DEALLOCATE PREPARE st2;

SET @c3 = (SELECT COUNT(*) FROM information_schema.STATISTICS
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_chat_observability'
             AND INDEX_NAME = 'idx_obs_backend_runmode');
SET @s3 = IF(@c3 = 0,
    'ALTER TABLE ai_chat_observability ADD INDEX idx_obs_backend_runmode (tenant_id, backend, run_mode, create_time)',
    'SELECT 1');
PREPARE st3 FROM @s3; EXECUTE st3; DEALLOCATE PREPARE st3;

-- 内部调用幂等台账（配额按 requestId 只计一次；短期保留即可）
CREATE TABLE IF NOT EXISTS ai_internal_request_log (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  request_id VARCHAR(64) NOT NULL COMMENT '调用方生成的请求编号',
  endpoint VARCHAR(64) NOT NULL COMMENT 'quota/precheck/recall/audit',
  result VARCHAR(64) DEFAULT NULL COMMENT '处理结果摘要',
  creator VARCHAR(64) DEFAULT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updater VARCHAR(64) DEFAULT NULL,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted BIT(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (id),
  UNIQUE KEY uk_internal_request (tenant_id, request_id, endpoint),
  KEY idx_internal_request_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='内部端点幂等台账';