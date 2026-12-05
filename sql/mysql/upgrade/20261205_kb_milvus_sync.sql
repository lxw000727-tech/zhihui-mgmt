-- 续批十三 · 第 2 部分：Milvus 增量同步水位与 tombstone
CREATE TABLE IF NOT EXISTS `ai_kb_milvus_sync_watermark` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tenant_id` bigint NOT NULL COMMENT '租户编号',
  `knowledge_id` bigint NOT NULL COMMENT '知识库编号',
  `perm_version` bigint NOT NULL COMMENT '已处理的权限版本',
  `segment_updated_at` bigint NOT NULL COMMENT '已处理的段更新时间（毫秒）',
  `event_id` varchar(64) NOT NULL COMMENT '已处理的事件编号',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_kb_sync` (`tenant_id`, `knowledge_id`)
) COMMENT='Milvus 增量同步水位（排序键 perm_version,segment_updated_at,event_id）';

CREATE TABLE IF NOT EXISTS `ai_kb_milvus_tombstone` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL,
  `knowledge_id` bigint NOT NULL,
  `segment_id` bigint NOT NULL COMMENT '被删除的段编号',
  `perm_version` bigint NOT NULL,
  `segment_updated_at` bigint NOT NULL,
  `event_id` varchar(64) NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `expire_time` datetime NOT NULL COMMENT '过期时间（保留策略）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_kb_tombstone_segment` (`segment_id`),
  KEY `idx_kb_tombstone_expire` (`expire_time`)
) COMMENT='Milvus 增量同步删除墓碑';
