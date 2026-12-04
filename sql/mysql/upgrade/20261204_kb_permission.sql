-- 阶段一修复：知识库权限模型（可重跑）
ALTER TABLE ai_knowledge
  ADD COLUMN dept_scope_mode VARCHAR(16) NOT NULL DEFAULT 'ALL' COMMENT 'ALL/CUSTOM',
  ADD COLUMN perm_version BIGINT NOT NULL DEFAULT 1 COMMENT '权限版本',
  ADD COLUMN indexed_perm_version BIGINT NOT NULL DEFAULT 1 COMMENT '已索引权限版本';

CREATE TABLE IF NOT EXISTS ai_knowledge_dept (
  id BIGINT NOT NULL AUTO_INCREMENT,
  knowledge_id BIGINT NOT NULL,
  dept_id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  creator VARCHAR(64) DEFAULT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updater VARCHAR(64) DEFAULT NULL,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted BIT(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (id),
  UNIQUE KEY uk_knowledge_dept (knowledge_id, dept_id),
  KEY idx_knowledge (knowledge_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识库-部门范围';

-- 存量 4 库回填默认值（幂等）
UPDATE ai_knowledge SET dept_scope_mode='ALL', perm_version=1, indexed_perm_version=1
WHERE deleted=0 AND dept_scope_mode IS NULL;
