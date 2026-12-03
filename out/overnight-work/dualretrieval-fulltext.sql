-- 双路检索 · 步骤1：ai_knowledge_segment 关键词路 FULLTEXT 索引
-- 环境实测：MySQL 8.4.5 / InnoDB / utf8mb4_unicode_ci / ngram_token_size=2 / root 具备 INDEX+ALTER
-- 执行前备份：out/overnight-work/backup-ai_knowledge_segment-20261203.sql
-- 正表执行耗时：523ms（3 行，tenant_id=1）
ALTER TABLE `ai_knowledge_segment`
    ADD FULLTEXT INDEX `ft_content` (`content`) WITH PARSER ngram;

-- 回滚（留档）：
-- ALTER TABLE `ai_knowledge_segment` DROP INDEX `ft_content`;