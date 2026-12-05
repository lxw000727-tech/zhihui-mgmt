-- 阶段二第 1 部分：事务性发件箱（outbox）。可重跑。
CREATE TABLE IF NOT EXISTS mq_outbox (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号',
  biz_type VARCHAR(64) NOT NULL COMMENT '业务类型，如 shipment.status.changed',
  biz_id VARCHAR(128) NOT NULL DEFAULT '' COMMENT '业务主键',
  event_key VARCHAR(191) NOT NULL COMMENT '事件幂等键（含租户语义，全局唯一）',
  exchange_name VARCHAR(128) NOT NULL COMMENT '目标交换机',
  routing_key VARCHAR(128) NOT NULL COMMENT '路由键',
  payload JSON NOT NULL COMMENT '业务负载',
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SENDING/SENT/DEAD',
  retry_count INT NOT NULL DEFAULT 0 COMMENT '已重试次数',
  next_retry_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '下次可投递时间',
  last_error VARCHAR(512) DEFAULT NULL COMMENT '最近一次失败原因（截断）',
  sent_time DATETIME DEFAULT NULL COMMENT '投递成功时间',
  trace_id VARCHAR(64) NOT NULL DEFAULT '' COMMENT '链路编号',
  tenant_id BIGINT NOT NULL DEFAULT 0 COMMENT '租户编号',
  creator VARCHAR(64) DEFAULT NULL COMMENT '创建者',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updater VARCHAR(64) DEFAULT NULL COMMENT '更新者',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted BIT(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  PRIMARY KEY (id),
  UNIQUE KEY uk_outbox_event_key (event_key) COMMENT '同一事件只能入表一次（业务幂等第一道闸）',
  KEY idx_outbox_due (status, next_retry_time) COMMENT '投递器扫描',
  KEY idx_outbox_biz (biz_type, biz_id) COMMENT '按业务反查'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='事务性发件箱';

-- 消费端幂等台账：同一 event_key 只处理一次（TX 内先占位，成功后落结果）
CREATE TABLE IF NOT EXISTS mq_consumed_event (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号',
  event_key VARCHAR(191) NOT NULL COMMENT '事件幂等键',
  consumer_group VARCHAR(64) NOT NULL COMMENT '消费组',
  status VARCHAR(16) NOT NULL DEFAULT 'PROCESSING' COMMENT 'PROCESSING/DONE',
  result VARCHAR(64) DEFAULT NULL COMMENT '处理结果摘要',
  tenant_id BIGINT NOT NULL DEFAULT 0 COMMENT '租户编号',
  creator VARCHAR(64) DEFAULT NULL COMMENT '创建者',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updater VARCHAR(64) DEFAULT NULL COMMENT '更新者',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted BIT(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  PRIMARY KEY (id),
  UNIQUE KEY uk_consumed_event (event_key, consumer_group),
  KEY idx_consumed_status (status, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='消费幂等台账';