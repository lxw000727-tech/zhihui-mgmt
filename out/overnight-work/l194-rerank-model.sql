-- L194：启用百炼重排模型（路径 B，绑定密钥行 id=3，tenant 1）
-- 幂等：同租户同类型同模型标识已存在则不重复插入
INSERT INTO ai_model
    (key_id, name, model, platform, type, sort, status, temperature, max_tokens, max_contexts,
     creator, create_time, updater, update_time, deleted, tenant_id)
SELECT 3, '百炼重排 gte-rerank-v2', 'gte-rerank-v2', 'TongYi', 6, 1, 0, NULL, NULL, NULL,
       '1', NOW(), '1', NOW(), 0, 1
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM ai_model
    WHERE tenant_id = 1 AND type = 6 AND model = 'gte-rerank-v2' AND deleted = 0
);
