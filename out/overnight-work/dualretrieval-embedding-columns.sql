-- 双路检索 · 步骤3：段落记录补记 embedding 模型名 + 配置版本
-- 执行前备份：out/overnight-work/backup-ai_knowledge_segment-step3-20261203.sql
-- 正表执行耗时：576ms（3 行）
ALTER TABLE `ai_knowledge_segment`
    ADD COLUMN `embedding_model` VARCHAR(128) NULL COMMENT '重嵌时使用的 embedding 模型',
    ADD COLUMN `embedding_version` VARCHAR(64) NULL COMMENT '重嵌时模型配置版本';

-- 回滚（留档）：
-- ALTER TABLE `ai_knowledge_segment` DROP COLUMN `embedding_model`, DROP COLUMN `embedding_version`;