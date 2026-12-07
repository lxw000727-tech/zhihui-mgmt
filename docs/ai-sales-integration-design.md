# AI × 销售 集成设计（零密钥阶段）

> 版本：2026-12-02 · 对应代码基线：`55f2d27c`（阶段 4 C2 原始订单层）
> 本文档的边界：**只做盘点与设计**。本阶段不接任何外部模型、不写任何密钥、不调用任何外部 AI 服务；文中出现的密钥入口均为“用户本人后续操作”。

---

## 0. 现状盘点（逐项有出处）

### 0.1 子域清单

| 子域 | Controller（`@RequestMapping`） | Service 实现 | 数据表 |
|---|---|---|---|
| chat | `AiChatConversationController` (`/ai/chat/conversation`)<br>`AiChatMessageController` (`/ai/chat/message`) | `AiChatConversationServiceImpl`<br>`AiChatMessageServiceImpl`<br>`AiBizDataQueryService`、`AiSensitiveGuard`、`AiUserCreateHandler` | `ai_chat_conversation`、`ai_chat_message`、`ai_chat_role` |
| image | `AiImageController` (`/ai/image`) | `AiImageServiceImpl` | `ai_image` |
| knowledge | `AiKnowledgeController` (`/ai/knowledge`)<br>`AiKnowledgeDocumentController` (`/ai/knowledge/document`)<br>`AiKnowledgeSegmentController` (`/ai/knowledge/segment`) | `AiKnowledgeServiceImpl`<br>`AiKnowledgeDocumentServiceImpl`<br>`AiKnowledgeSegmentServiceImpl` | `ai_knowledge`、`ai_knowledge_document`、`ai_knowledge_segment` |
| mindmap | `AiMindMapController` (`/ai/mind-map`) | `AiMindMapServiceImpl` | `ai_mind_map` |
| model | `AiApiKeyController` (`/ai/api-key`)<br>`AiChatRoleController` (`/ai/chat-role`)<br>`AiModelController` (`/ai/model`)<br>`AiToolController` (`/ai/tool`) | `AiApiKeyServiceImpl`<br>`AiChatRoleServiceImpl`<br>`AiModelServiceImpl`<br>`AiToolServiceImpl` | `ai_api_key`、`ai_chat_role`、`ai_model`、`ai_tool` |
| music | `AiMusicController` (`/ai/music`) | `AiMusicServiceImpl` | `ai_music` |
| workflow | `AiWorkflowController` (`/ai/workflow`) | `AiWorkflowServiceImpl` | `ai_workflow` |
| write | `AiWriteController` (`/ai/write`) | `AiWriteServiceImpl` | `ai_write` |
| 平台定制 | `AiChatMessageController` 内联业务问答 | `AiBizDataQueryService` / `AiSensitiveGuard` | `ai_query_audit`（无 DO，`JdbcTemplate` 直写，见 `AiBizDataQueryService.java:344`） |

代码位置：`yudao-module-ai/src/main/java/cn/iocoder/yudao/module/ai/`（`controller/admin/*`、`service/*`、`dal/dataobject/*`）。

### 0.2 模型配置现状（只报状态，不读密钥值）

- `ai_model` = **0 行**；`ai_api_key` = **0 行**。即：**当前未配置任何模型与密钥**。
- `application.yaml` 中 OpenAI/Anthropic/DashScope/DeepSeek/Gemini/豆包/混元/硅基流动等均为 `${ENV_VAR:sk-xxxx}` 占位，未写入真实密钥。
- `AiModelFactory` 按平台 + apiKey + url 创建 Chat/Image/Embedding 模型（`framework/ai/core/model/AiModelFactory.java`），密钥来源为库表 `ai_api_key`，不在代码中硬编码。
- 结论：AI 相关接口可正常加载（见 0.3/0.4 的 200 响应），但**任何真实模型调用都会因缺少密钥/模型而不可用**；这是预期的零密钥状态。

### 0.3 知识库与向量存储

- `ai_knowledge` = 0、`ai_knowledge_document` = 0、`ai_knowledge_segment` = 0（知识库为空）。
- 向量存储配置见 `application.yaml`：Redis 向量索引 `knowledge_index`（默认初始化）、Qdrant `127.0.0.1:6334`、Milvus `127.0.0.1:19530`；当前无需启用任一外部向量库即可保持零调用。

### 0.4 工作流引擎

- 后端启动日志：`org.flowable.engine.impl.ProcessEngineImpl - ProcessEngine default created` → **Flowable 引擎加载正常**。
- `ai_workflow` = 0 行；`GET /ai/workflow/page` 返回 `code=0, total=0` → 引擎可用、暂无 AI 工作流定义。
- `GET /ai/model/page`、`GET /ai/knowledge/page`、`GET /ai/api-key/page` 均 `code=0, total=0`，说明模块装配完整、仅缺数据。

### 0.5 AI 菜单与授权现状

AI 菜单（`system_menu`）：

| id | 名称 | 类型 | 路径/组件 | 权限标识 |
|---|---|---|---|---|
| 792 | 小普智询 | 菜单(2) | `/ai/chat` → `ai/chat/index/index.vue` | — |
| 5150 | 知识库管理 | 目录(1) | `/ai-knowledge` | — |
| 5151/5152/5153 | 知识库列表 / 知识文档管理 / 召回测试 | 菜单(2) | 见库 | — |
| 5154/5155/5156/5157 | 知识库查询/新增/修改/删除 | 按钮(3) | — | `ai:knowledge:query/create/update/delete` |
| 13488 | 邮件中心 | 菜单(2) | 非 AI，仅因路径含 `ai` 被检索命中 | — |

授权（`system_role_menu`，`deleted=0`，仅统计上述 AI 菜单 id 792/5150-5157）：

| 租户 | 角色 | 可见 AI 菜单 |
|---|---|---|
| 1 | 1 超级管理员 | 792、5150–5157（全部 9 项） |
| 1 | 20103 总经理 / 20104 总经理助理 / 20126 人事专员 / 20128 审计只读 | **无** |
| 100 | 10101 超级管理员 | 792、5150–5157（全部 9 项） |
| 100 | 10103/10104/10126/10128 | **无** |

补充：`ai_model` / `ai_api_key` / `ai_chat_role` 目前**没有对应菜单**，只有接口；启用 AI 时必须由用户本人决定是否补菜单与授权（属授权类变更，本阶段不做）。

### 0.6 既有可复用能力（“小普智询”）

- `AiBizDataQueryService`：按部门矩阵（`DEPT_MATRIX`，`AiBizDataQueryService.java:64-86`）拦截/放行 STOCK、WORK_ORDER、QC、PURCHASE、SALE 五个只读域；SALE 域已可查销售订单。
- `AiSensitiveGuard`：对资金与总账、利润与毛利、金额汇总、员工薪酬、员工个人隐私、价格与成本、考勤明细共 **7 类**敏感口径做部门/角色白名单校验（`AiSensitiveGuard.java:47-95`；类注释中的“9 类”为历史口径，以代码 `CATEGORIES` 实有 7 类为准）。
- `ai_query_audit`：记录提问人、部门、域、审计类型、问题原文（`AiBizDataQueryService.java:344`）。
- 结论：方案二应**复用**该矩阵 + 守卫 + 审计，而不是另起一套问答。

### 0.7 盘点证据

- 表行数：`SELECT COUNT(*) FROM ai_*` 全为 0（`ai_api_key/ai_chat_*/ai_image/ai_knowledge*/ai_mind_map/ai_model/ai_music/ai_query_audit/ai_tool/ai_workflow/ai_write`）。
- 接口：`GET /ai/workflow/page`、`/ai/model/page`、`/ai/knowledge/page`、`/ai/api-key/page` 均为 `code=0`。
- 代码：上表路径均在 `yudao-module-ai/src/main/java/...`；配置在 `yudao-server/src/main/resources/application.yaml`（`spring.ai.*`、`yudao.ai.*`）。
- 全程未读取、未输出任何密钥值；未向任何外部模型发起请求。

---

## 1. 方案一：销售订单录入助手（原始单解析 → 结构化建议 → 人工确认）

### 1.1 定位与边界

客户把要货计划/采购订单（Excel/PDF/图片）发来时，助手只负责**把文件内容整理成候选行**，落库仍走阶段 4 已建成的原始订单层。AI **不直接建销售订单、不直接转换、不猜价格**。

### 1.2 链路

1. 用户上传原文件 → 调用现有附件上传，得到 `file_url`（原文件不可变，仅作为 `erp_raw_order.file_url` 留痕）。
2. 助手解析：模型输出 JSON 候选行 `{lineNo, customerItemCode, quantity, deliveryDate, customerPrice(参考价)}`。
3. 用户在界面逐行确认/修改；系统用 `GET /erp/raw-order/match-suggestions?customerId=&customerItemCode=` 给出物料匹配建议（含归一化辅助匹配，**必须人工确认**）。
4. 确认后调用 `POST /erp/raw-order/receive` 落原始单（生成版本快照 v1）。
5. 转系统单仍由用户显式调用 `POST /erp/raw-order/convert`（行级条件更新、幂等键、守恒/缺价/客户冻结校验全部复用阶段 4 实现）。

### 1.3 数据口径

- 原始单/行：`erp_raw_order`、`erp_raw_order_item`；转换映射：`erp_raw_order_convert_map`；物料对照：`erp_customer_item_map`。
- 客户参考价只写入 `erp_raw_order_item.customer_price`，**不得**作为销售订单成交价默认值；成交价必须由价格政策/最近成交价带出并可改，缺价拦截（`erp_raw_order` 转换规则 ③）。
- 文件解析结果不落库为“系统订单”，只作为原始单内容；原文件 `file_url` 不可修改（现有错误码 `1030605017`）。

### 1.4 权限与租户隔离

- 复用 `erp:raw-order:create/update/convert/query`（`ErpRawOrderController` 的 `@PreAuthorize`）。
- 数据权限：原始单表未纳入 `DataPermissionBusinessConfiguration`，方案实施时按 `tenant_id` + 客户归属/部门控制；租户 100 只读。
- AI 会话侧沿用 `AiChatMessageServiceImpl` 的登录用户与租户上下文，模型调用只传脱敏后的单行文本，不传整库。

### 1.5 模型配置依赖（用户本人后续操作）

- 需要一个支持结构化输出的 Chat 模型（在 AI 管理新建模型 + API 密钥后启用）。
- 解析失败/无密钥时必须**降级为手工录入**，不得阻塞业务。

### 1.6 不做清单

- 不自动创建客户、产品、客户物料对照；匹配不上硬拦截并给“建对照”入口。
- 不自动转换、不自动审核、不自动改价、不默认 0 价。
- 不对扫描件做 OCR 承诺（v1 仅文本型 PDF/Excel；OCR 作为后续独立评估）。
- 不把解析结果写入 `erp_sale_order` / `erp_sale_order_items`。

### 1.7 验收指标（实施时）

- 10 行文件 → 解析候选行 ≥ 8 行命中；人工修改后 `receive` 成功；版本快照可查；`convert` 的守恒/幂等/缺价拦截全部沿用现有验收。

---

## 2. 方案二：销售数据问答（只读、带单据号与出处）

### 2.1 定位与边界

在现有“小普智询”里扩展 SALE 域问答：回答必须**带单据号 + SQL/接口出处**，只读，不执行任何写操作。

### 2.2 链路

1. 用户提问 → `AiSensitiveGuard` 先判敏感口径（金额汇总/薪酬/成本等），命中则拒绝并留痕。
2. `AiBizDataQueryService` 识别业务域；SALE 域按部门矩阵放行（总经办/销售部/仓储部/计划部/财务部）。
3. 执行**固定的只读查询**（不拼接用户输入到 SQL）：销售订单、出库、退货、退款、发票。
4. 回答模板强制包含：单据号（`no`）、关键数量/金额、数据时间、查询出处（接口路径或 SQL 标识）。
5. 全量写入 `ai_query_audit`（`AI_BIZ_QUERY` / `AI_BIZ_DENY` / `AI_SENSITIVE_REFUSAL`）。

### 2.3 数据口径（只读表）

- 订单：`erp_sale_order`、`erp_sale_order_items`
- 出库：`erp_sale_out`、`erp_sale_out_items`
- 退货：`erp_sale_return`、`erp_sale_return_items`
- 退款：`erp_sale_refund`
- 开票：`erp_finance_invoice`、`erp_finance_receipt`
- 现有接口：`/erp/sale-order/page`、`/erp/sale-out/page`、`/erp/sale-return/page`、`/erp/sale-refund/page`、`/erp/finance-invoice/page`
- 金额口径以现有页面/报表为准；敏感汇总由 `AiSensitiveGuard` 拦截。

### 2.4 权限与租户隔离

- 部门矩阵（`DEPT_MATRIX`）决定可问域；`PermissionApi`/角色白名单决定敏感口径。
- 查询必须带 `tenant_id`（MyBatis 租户插件）；租户 100 只读。
- 审计表记录 `user_id/username/dept_name/domain/audit_type/question/tenant_id`。

### 2.5 模型配置依赖

- 可选：有 Chat 模型时用自然语言组织答案；**无密钥时降级为规则模板**（直接返回 SQL 结果 + 出处），保证功能可用。

### 2.6 不做清单

- 不做跨租户查询；不做写操作；不做“预测/建议改单”。
- 不把用户问题直接拼进 SQL；不返回无单据号的汇总数字。
- 不绕过敏感守卫；不读取密钥。

### 2.7 验收指标（实施时）

- 任意答案含 ≥1 个单据号 + 出处；越权部门提问被拒并留痕；租户隔离抽样通过。

---

## 3. 方案三：回款风险提示（确定性评分，只提示）

### 3.1 定位与边界

按账期与历史回款计算逾期风险分，输出**提示清单**；不锁单、不改单、不自动催收。

### 3.2 数据口径

- 订单：`erp_sale_order`（`order_time`、`total_price`、`deposit_price`、`out_count`、`status`）
- 出库/签收：`erp_sale_out`（`out_time`、`sign_status`）
- 回款：`erp_finance_receipt`（业务类型/单据、金额、状态）
- 退货/退款：`erp_sale_return`、`erp_sale_refund`（冲减应收）
- 开票：`erp_finance_invoice`（已开票额）
- **账期数据缺口**：`erp_customer` 无 credit/账期字段（已核 `SHOW COLUMNS`）。v1 使用可配置的默认账期（如 30 天）+ 客户级覆盖配置（新增配置项需另行评审，不在本阶段改表）；缺账期时标注“账期未配置”，不臆测。

### 3.3 评分（确定性、可解释）

- `应收 = 订单 total_price - 已退款`
- `已回 = Σ 有效收款单金额`；`回款率 = 已回 / 应收`
- `逾期天数 = today - (出库日/订单日 + 账期)`
- 风险分（0–100）= 逾期权重 60% + 回款率权重 30% + 开票缺口权重 10%；分档：低/中/高。
- 输出字段：订单号、客户、应收、已回、逾期天数、风险分、分档、依据（SQL 标识）。

### 3.4 权限与租户隔离

- 销售/财务角色可见；按数据权限（SELF/DEPT/ALL）过滤订单。
- 租户隔离；租户 100 只读。
- 不展示薪酬/成本/利润等敏感口径。

### 3.5 模型配置依赖

- 核心分数完全由 SQL 计算；模型仅用于把结果转成自然语言解释（可选）。无密钥时直接展示表格。

### 3.6 不做清单

- 不自动冻结客户、不自动改信用、不自动改订单/发票。
- 不发送外部催收消息；不生成无出处的金额。
- 不新增数据库列（账期缺口先以配置/提示处理，改表需单独立项）。

### 3.7 验收指标（实施时）

- 对 10 张已出库订单，风险分可复算；逾期/回款率与 SQL 一致；无写操作。

---

## 4. 启用 AI：需要用户本人做的事

> 以下步骤均需**用户本人**在具备权限的账号下完成；本阶段不代配、不代填、不写任何密钥。

1. **准备账号与租户**：租户 1 的超级管理员（当前仅角色 1/10101 拥有 AI 菜单）。
2. **配置 API 密钥**：入口 `POST /ai/api-key/create`（对应 `AiApiKeyController`）。当前 `system_menu` 中**没有** API 密钥/模型管理菜单，需先决定是否补菜单并授权（授权类变更）；也可由管理员在受控环境调用接口创建。密钥只存 `ai_api_key` 表，不写入代码/文档。
3. **配置模型**：`POST /ai/model/create`（`AiModelController`），选择平台（OpenAI/DeepSeek/DashScope 等）、类型（chat/image/embedding）、模型名，并关联上一步的密钥。
4. **（可选）知识库**：`POST /ai/knowledge/create` → `POST /ai/knowledge/document/create` 上传文档；向量库默认 Redis `knowledge_index`，如需 Qdrant/Milvus 需自行启动并改配置。
5. **（可选）角色授权**：把 792/5150–5157 授予实际使用角色（当前仅超管）。
6. **验证**：用 `/ai/chat/message/send` 发一条只读问题，确认返回；检查 `ai_query_audit` 有记录。
7. **安全要求**：密钥不进入 Git、不贴聊天、不写进度文件；轮换时在 AI 管理更新，不修改代码。

当前状态提醒：`ai_model`/`ai_api_key`/`ai_knowledge*` 全为 0，**在上述步骤完成前，所有 AI 能力保持不可用（这是预期行为）**。

---

## 5. 全局红线（三案共同遵守）

- 租户 100 只读，零业务写入。
- AI 不直接写业务表；一切落库走既有 Service/接口，且需人工确认。
- 不改 `updateStockCountReserved` / `updateSaleOrderDeliveryStatus` 函数体、MES `erp_return_no`/`erp_out_no` 联动、`mes_cal_plan`。
- 不新增本阶段未列明的表/列；不修改任何账号密码。
- 不接外部模型、不写密钥、不调用外部 AI（本阶段）。