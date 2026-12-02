# AI 键后冒烟清单（用户填写密钥后按序执行）

> 前提：用户本人已在租户 1 配置 **API 密钥** 与 **模型**。本清单不包含任何密钥值；执行人不要在本文件或聊天中记录密钥。
> 入口：admin 登录 → 左侧「AI 大模型 → 控制台」。

## 1. 配置 API 密钥

- 页面：`AI 大模型 → 控制台 → API 密钥`（菜单 794，组件 `ai/model/apiKey/index.vue`）
- 操作：新建 → 名称、平台（OpenAI / DeepSeek / DashScope 等）、API Key、可选自定义 URL
- 预期：列表新增一行；密钥列显示掩码（前 4 + `****` + 后 4）；`GET /admin-api/ai/api-key/page` 返回的 `apiKey` 为掩码
- 注意：编辑时如需更换密钥直接输入新值；保留掩码保存不会覆盖库内原值

## 2. 配置模型

- 页面：`AI 大模型 → 控制台 → 模型配置`（菜单 800，组件 `ai/model/model/index.vue`）
- 先建 **Chat 模型**：选择平台、填写模型名（如 `deepseek-chat` / `gpt-4o-mini`），绑定第 1 步的密钥，类型 chat
- 再建 **Embedding 模型**（知识库必需）：类型 embedding，模型如 `text-embedding-3-small` / `text-embedding-v3`，绑定同一或对应密钥
- 预期：`GET /admin-api/ai/model/page` 可见两条；`temperature`/`maxTokens` 可按默认

## 3. 知识库建库与语料上传

- 页面：`知识库管理`（菜单 5150）
- 操作：新建知识库 → 选择第 2 步的 **Embedding 模型** → topK（如 5）、相似性阈值（如 0.5）
- 上传语料（3 篇，位于 `E:\xm\backup\rebuild-scripts\out\overnight-work\corpus\`）：
  - `sales-order-sop.md`、`return-refund-sop.md`、`invoice-sop.md`
- 预期：`GET /admin-api/ai/knowledge/page`、`/ai/knowledge/document/page` 有数据；等待分段后 `/ai/knowledge/segment/page` 行数 > 0
- 若分段失败：检查 Embedding 模型是否可用/密钥是否有效；文档应停留在“已上传未分段”

## 4. 小普智询三域问答（只读）

接口：`POST /admin-api/ai/chat/message/send`，Header `tenant-id: 1`，Body 示例 `{"conversationId": <新建会话id>, "content": "..."}`

| 域 | 提问示例 | 预期 |
|---|---|---|
| 销售 | 最近销售订单情况 | 返回销售单号/客户/数量/状态，答案含单据号；`ai_query_audit` 新增 `AI_BIZ_QUERY` SALE |
| 库存 | 查一下库存现有量 | 返回库存 Top 物料与数量；审计 STOCK |
| 采购 | 采购订单情况 | 返回采购单号/供应商/数量/状态；审计 PURCHASE |

- 越权校验：用 `luodan`（人力资源部）提问“库存情况”，应返回业务上下游越权提示，审计 `AI_BIZ_DENY`

## 5. 知识库召回

- 提问：“退货退款上限怎么算” / “开票作废怎么处理”
- 预期：答案引用知识库文档内容；`ai_knowledge_segment` 有召回；审计正常

## 6. 接口级复核

| 检查 | 路径 | 预期 |
|---|---|---|
| 模型列表 | `GET /admin-api/ai/model/page` | code=0，含 chat/embedding 两条 |
| 密钥掩码 | `GET /admin-api/ai/api-key/page` | `apiKey` 为掩码 |
| 知识库 | `GET /admin-api/ai/knowledge/page` | 有记录，`embeddingModelId` 有效 |
| 文档/分段 | `/ai/knowledge/document/page`、`/ai/knowledge/segment/page` | 文档已上传；分段最终 > 0 |
| 审计 | `SELECT audit_type, domain, COUNT(*) FROM ai_query_audit GROUP BY 1,2` | 出现 `AI_BIZ_QUERY` 等记录 |

## 7. 失败处置

- 若模型调用报“模型不存在/密钥无效”：回到第 1/2 步检查密钥与模型绑定，不要改代码。
- 若知识库分段失败：优先确认 embedding 模型类型与密钥；文档可重试分段，不伪造分段结果。
- 所有验证只读，不应产生业务单据；如出现写操作请立即停止并反馈。