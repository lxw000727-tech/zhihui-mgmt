-- 阶段二第 4 部分：销售订单批量导入（异步专道）。可重跑。
CREATE TABLE IF NOT EXISTS erp_sale_order_import_task (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '任务编号',
  file_name VARCHAR(255) NOT NULL COMMENT '原始文件名',
  file_hash VARCHAR(64) NOT NULL COMMENT '文件 SHA-256（幂等键之一）',
  operator_id BIGINT NOT NULL COMMENT '操作人（幂等键之一）',
  status VARCHAR(16) NOT NULL DEFAULT 'TODO' COMMENT 'TODO/PROCESSING/DONE/PARTIAL_FAILED/FAILED',
  total_rows INT NOT NULL DEFAULT 0 COMMENT '总行数',
  success_rows INT NOT NULL DEFAULT 0 COMMENT '成功行数',
  failed_rows INT NOT NULL DEFAULT 0 COMMENT '失败行数',
  error_msg VARCHAR(512) DEFAULT NULL COMMENT '整体失败原因（如文件无法解析）',
  tenant_id BIGINT NOT NULL DEFAULT 0 COMMENT '租户编号',
  creator VARCHAR(64) DEFAULT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updater VARCHAR(64) DEFAULT NULL,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted BIT(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (id),
  UNIQUE KEY uk_import_task_hash_operator (tenant_id, file_hash, operator_id) COMMENT '同人同文件只建一个任务',
  KEY idx_import_task_operator (tenant_id, operator_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='销售订单导入任务';

CREATE TABLE IF NOT EXISTS erp_sale_order_import_row (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '行编号',
  task_id BIGINT NOT NULL COMMENT '任务编号',
  row_no INT NOT NULL COMMENT 'Excel 行号（从 2 开始，含表头）',
  status VARCHAR(16) NOT NULL DEFAULT 'TODO' COMMENT 'TODO/DONE/FAILED',
  customer_name VARCHAR(255) DEFAULT NULL COMMENT '客户名称（原始值）',
  product_name VARCHAR(255) DEFAULT NULL COMMENT '产品名称（原始值）',
  quantity VARCHAR(64) DEFAULT NULL COMMENT '数量（原始值）',
  price VARCHAR(64) DEFAULT NULL COMMENT '单价（原始值）',
  order_id BIGINT DEFAULT NULL COMMENT '成功时生成的销售订单编号',
  error_code INT DEFAULT NULL COMMENT '失败时的业务错误码（与手工建单同码）',
  error_msg VARCHAR(512) DEFAULT NULL COMMENT '失败原因',
  tenant_id BIGINT NOT NULL DEFAULT 0 COMMENT '租户编号',
  creator VARCHAR(64) DEFAULT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updater VARCHAR(64) DEFAULT NULL,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted BIT(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (id),
  KEY idx_import_row_task (task_id, row_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='销售订单导入明细行';