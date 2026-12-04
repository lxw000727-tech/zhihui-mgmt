# 模型切换批：改动前原值备份（可回滚）

- 备份时间：2026-12-04（本批执行时实查）
- 数据库：MySQL `127.0.0.1:3306/ruoyi-vue-pro`
- 备份范围：`ai_model` 全表 6 行、`ai_chat_role` 全表 2 行（均为本批可能触及或需对账的行；未备份 `ai_api_key` 密钥明文，报告不落密钥）
- 回滚方式：按本文件「原值」列逐字段 UPDATE 回去即可；本批未删除任何行

## 一、ai_model 原值（改动前）

列顺序：id | key_id | name | model | platform | type | sort | status | temperature | max_tokens | max_contexts | creator | create_time | updater | update_time | deleted | tenant_id

```
3	3	百炼向量	text-embedding-v3	TongYi	5	1	0	NULL	NULL	NULL	9500	2026-12-02 11:44:13	9500	2026-12-02 11:44:13	\0	1
4	3	qwen3.7-plus	qwen3.7-plus	TongYi	1	1	0	0.7	4096	20	9500	2026-12-02 17:14:11	9500	2026-12-04 11:08:32	\0	1
5	3	qwen3.8 flash	qwen3.8-flash	TongYi	1	2	0	0.7	4096	20	9500	2026-12-02 17:15:16	9500	2026-12-02 17:15:16	\0	1
6	11	qwen3.7	qwen3.7-plus	TongYi	1	1	0	0.7	4096	20	9500	2026-12-02 18:08:38	9500	2026-12-04 11:11:27	\0	1
7	11	Qwen3.8 Flash	qwen3.8-flash	OpenAI	1	2	0	0.7	4096	20	9500	2026-12-02 18:08:38	9500	2026-12-02 18:08:38	\0	1
8	3	百炼重排 gte-rerank-v2	gte-rerank-v2	TongYi	6	1	0	NULL	NULL	NULL	1	2026-12-02 23:56:23	1	2026-12-03 00:12:05	\0	1
```

类型对照：type 1=CHAT、5=EMBEDDING、6=RERANK；status 0=开启。

## 二、ai_chat_role 原值（改动前）

列顺序：id | name | avatar | category | description | system_message | user_id | model_id | knowledge_ids | tool_ids | mcp_client_names | public_status | sort | status | creator | create_time | updater | update_time | deleted | tenant_id

```
2	TEST-AILIVE-20261202-小普智询	http://localhost/avatar.png	TEST-AILIVE	TEST-AILIVE 冒烟角色（百炼兼容 DeepSeek V4.1 Flash + 知识库3）	你是拓普 ERP 的小普智询助手。业务数据问题必须严格依据工具返回的数据，不得编造；知识库问题必须依据召回片段原文，找不到依据时明确说明。ERP 审核状态码固定为：10=未审核、20=已审核；禁止把 status=10 说成已完成，禁止反转状态分布数字；状态分布必须原样引用数据中的数字，不得自行重算。	NULL	6	3			 1	0	9500	2026-12-02 17:54:03	9500	2026-12-02 18:41:46	\0	1
3	TEST-AILIVE-20261202-无知识库	http://localhost/avatar.png	TEST-AILIVE	TEST-AILIVE 非流式无知识库回归	你是拓普 ERP 助手，直接回答用户。	NULL	6			2	0	9500	2026-12-02 18:47:34	9500	2026-12-02 18:47:34	\0	1
```

## 三、本批计划改动（仅这些，改后见后续日志）

1. `ai_model` id=6：恢复为 Basline DeepSeek 行 —— name=`DeepSeek V4.1 Flash`、model=`deepseek-v4.1-flash`、key_id=11、platform=`OpenAI`、type=1、status=0、sort=1（其余列不动）。
2. `ai_model` id=7（model=qwen3.8-flash、key_id=11、type=1、status=0，实查唯一）：sort 2→0。
3. `ai_chat_role` id=2：model_id 6→7（knowledge_ids=3、status、tenant_id、sort 均不动）。
4. 其余行（id=3 向量、id=4 qwen3.7-plus、id=5 qwen3.8 flash/key3、id=8 重排）一律不动。

> 说明：id=6 在改动前已被用户于 2026-12-04 11:11 改成 `qwen3.7/qwen3.7-plus`，DeepSeek 行已不存在；按指令「恢复 id=6 优先」，本批把 id=6 覆写回 DeepSeek。qwen3.7-plus（百炼原生 key3）那行仍是 id=4，未动。
## 四、新增行（经用户授权，2026-12-04）

`ai_chat_role` 原有数据中 **不存在 id=1**（连软删除行也没有）。为修复前端 `AI_DEFAULT_ROLE_ID=1` 导致的初始化失败，经用户确认新增：

| 字段 | 值 |
| --- | --- |
| id | 1 |
| name | 小普智询 |
| avatar | http://localhost/avatar.png |
| category | 小普智询 |
| description | 小普智询默认角色（qwen3.8-flash + 知识库3） |
| system_message | 复制自角色 id=2（小普智询业务约束原文） |
| user_id | NULL |
| model_id | 7（qwen3.8-flash，key11） |
| knowledge_ids | 3 |
| tool_ids / mcp_client_names | 空 |
| public_status | 0 |
| sort | 0 |
| status | 0（开启） |
| creator/updater | 9500 |
| deleted | 0 |
| tenant_id | 1 |

回滚（仅删除本批新增行，不影响 id=2/3）：

```sql
DELETE FROM ai_chat_role WHERE id=1 AND name='小普智询';
```
