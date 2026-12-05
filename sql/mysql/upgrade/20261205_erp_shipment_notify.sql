-- 阶段二第 2 部分：发运通知（站内通知，独立表）。可重跑。
--
-- 取舍说明：不复用 system_notify_message，原因见 final-completion-report.md 第 2 部分：
--   1) 本页权限串为 erp:shipment-notify:query，属 ERP 域，复用 system 表需改 system 权限或前端越权调用；
--   2) system 站内信是"我的全部通知"，无法按发运单/节点维度查询与追溯；
--   3) 消费端需要 (event_key, receiver_id) 级别的幂等，独立表可加唯一键约束。
CREATE TABLE IF NOT EXISTS erp_shipment_notify (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号',
  shipment_id BIGINT NOT NULL COMMENT '发运单编号',
  shipment_no VARCHAR(32) DEFAULT NULL COMMENT '发运单号（冗余，便于展示）',
  order_id BIGINT DEFAULT NULL COMMENT '销售订单编号',
  order_no VARCHAR(32) DEFAULT NULL COMMENT '销售订单号（冗余）',
  node_type VARCHAR(16) NOT NULL COMMENT '节点：LOADED/SHIPPED/SIGNED',
  node_time DATETIME DEFAULT NULL COMMENT '节点发生时间',
  title VARCHAR(128) NOT NULL COMMENT '通知标题',
  content VARCHAR(512) NOT NULL COMMENT '通知正文',
  receiver_id BIGINT NOT NULL COMMENT '接收人（system_users.id）',
  read_status BIT(1) NOT NULL DEFAULT b'0' COMMENT '是否已读',
  read_time DATETIME DEFAULT NULL COMMENT '阅读时间',
  event_key VARCHAR(191) NOT NULL COMMENT '事件幂等键（与 mq_outbox.event_key 同源）',
  tenant_id BIGINT NOT NULL DEFAULT 0 COMMENT '租户编号',
  creator VARCHAR(64) DEFAULT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updater VARCHAR(64) DEFAULT NULL,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted BIT(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (id),
  UNIQUE KEY uk_shipment_notify_event_receiver (event_key, receiver_id) COMMENT '同一事件同一接收人只一条',
  KEY idx_shipment_notify_receiver (tenant_id, receiver_id, read_status, id) COMMENT '我的通知列表/未读数',
  KEY idx_shipment_notify_shipment (tenant_id, shipment_id) COMMENT '按发运单追溯'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='发运通知（站内）';