# 模型切换实测批最终报告：主模型 qwen3.8-flash + 评测重测 + 小普智询初始化定因

- 项目：`E:\xm\yudao-vue-pro`，分支 snapshot，HEAD `ff817fe7`（本批无代码改动）
- 验证实例：**48085**（本批临时启动，jar 构建 2026-12-04 02:36，已完成全部冒烟、评测与初始化修复复测；**现已停止，PID 27872**）
- 用户实例 **48082（PID 36808）全程未重启、未停止**
- 数据库：MySQL `ruoyi-vue-pro`（48082 与 48085 同库）；评测/冒烟均在租户 1
- 前端仓 `E:\xm\tuopu-ui` 只读，未改
- 备份：`out/overnight-work/model-switch-qwen-backup.md`；过程日志：`out/overnight-work/model-switch-qwen-log.md`

## 结论摘要

1. **主模型已切到 qwen3.8-flash（key 11 百炼兼容模式，ai_model id=7）**，TEST-AILIVE 角色 id=2 的 modelId=7；DeepSeek 行已按基线恢复到 id=6，sort=1 作为备用。
2. **qwen3.8-flash 实测可用**：真实对话生成、知识库召回、工具查数、敏感/越权/无依据拒答、AI 起草销售订单全部通过；证据见下。
3. **小普智询初始化失败的根因不是模型/排序，而是数据缺口**：前端硬编码 `roleId=1`，而 `ai_chat_role` 只有 id=2、3，**没有 id=1**，后端抛「聊天角色不存在」。经用户确认授权，已**新增 `ai_chat_role` id=1（小普智询，model_id=7、knowledge_ids=3、tenant=1、status=0）**，前端未改；复测 `roleId=1` 建会话成功并完成知识库问答（见 3.1）。回滚只需 `DELETE FROM ai_chat_role WHERE id=1`。
4. **评测口径存在实质问题**：提示词中的 95.00%（57/60）对应的是 `AiEvalDomainAccuracyTest`——**离线规则分类器**，不调用任何对话模型。重跑结果仍为 57/60，但它对 qwen/DeepSeek 的切换**在构造上不敏感**，不能作为「qwen 答对几题」的证据。仓库与历史产物中不存在带标准答案的 60 题生成质量评测集（检索集只有 expectedSegmentId，域集只有 expectedDomain），按「不许自造题目充数」未编造答案集。详见第五节。
5. **召回无退化**：同脚本同参数（KB id=3、topK=10）实测 recall@5/@10 = **100.00%（60/60）**，高于提示词基线的 98.33%（59/60）。原因是基线之后已上线双路召回+RRF（`final-report-dualimpl.md` 实测同为 60/60），本批未动向量/重排，符合「召回只取决于向量+重排」的判断。
6. **48082 无需重启即可读到新配置**（证据见第七节）；但**重启也不能修复小普智询初始化错误**，两者无关。

## 一、步骤0：现状对账（改前 → 改后）

### 1.1 ai_model

| id | 改前 | 改后 | 是否本批改动 |
| --- | --- | --- | --- |
| 3 | 百炼向量 text-embedding-v3 / key3 / type5 / sort1 / 开 | 同左 | 否（向量，禁止动） |
| 4 | qwen3.7-plus / qwen3.7-plus / key3 / type1 / sort1 / 开 | 同左 | 否（用户另一行） |
| 5 | qwen3.8 flash / qwen3.8-flash / key3 / type1 / sort2 / 开 | 同左 | 否（百炼原生 key，未被选为目标） |
| 6 | **qwen3.7 / qwen3.7-plus / key11 / type1 / sort1 / 开**（用户 11:11 改坏） | **DeepSeek V4.1 Flash / deepseek-v4.1-flash / key11 / OpenAI / type1 / sort1 / 开** | **是：恢复基线** |
| 7 | Qwen3.8 Flash / qwen3.8-flash / key11 / OpenAI / type1 / sort2 / 开 | 同左，**sort 0** | **是：设默认** |
| 8 | 百炼重排 gte-rerank-v2 / key3 / type6 / sort1 / 开 | 同左 | 否（重排，禁止动） |

- 目标行唯一性：`model=qwen3.8-flash AND key_id=11 AND type=1 AND status=0` 实查仅 id=7；id=5 虽同名但 key_id=3，未选。
- 截图「没有 DeepSeek 行」「没有 sort=0 行」均与实查一致，原因是 id=6 被用户改成 qwen3.7、且所有 CHAT 行 sort≥1。

### 1.2 ai_chat_role

| id | 改前 | 改后 |
| --- | --- | --- |
| 2 | TEST-AILIVE-20261202-小普智询 / model_id=6 / knowledge_ids=3 / sort1 / status0 / tenant1 | model_id=**7**，其余（含 knowledge_ids=3、status、sort、tenant）未动 |
| 3 | TEST-AILIVE-20261202-无知识库 / model_id=6 / 空知识库 | 未动（其 model_id=6 现在指向恢复后的 DeepSeek） |
| 1 | **不存在（无 id=1，含软删除也无）** | **新增：小普智询 / model_id=7 / knowledge_ids=3 / sort0 / status0 / tenant1**（经用户授权，用于修复前端 roleId=1） |

### 1.3 默认对话模型选取逻辑（代码实查）

`AiModelServiceImpl.getRequiredDefaultModel(type)` → `AiChatMapper.selectFirstByStatus(type, CommonStatusEnum.ENABLE)`：

```java
selectOne(new QueryWrapperX<AiModelDO>()
    .eq("type", type).eq("status", status)
    .limitN(1).orderByAsc("sort"));
```

- `type=1(CHAT)` + `status=0(开启)`，按 `sort` 升序取第一条；
- **sort 不要求唯一**（无唯一约束、无次级排序）；当前 id=4 与 id=6 并列 sort=1，但默认行由 sort=0 唯一确定；
- SQL 无显式租户条件，租户由 MyBatis-Plus 租户插件追加，即「本租户内」第一条。
- 实测验证：无 roleId 建会话（zhangwei/9506）→ conversation 96，`modelId=7`、`model=qwen3.8-flash`。

### 1.4 小普智询初始化失败定因

前端 `ConversationList.vue:151` `AI_DEFAULT_ROLE_ID = 1`，`:382` 创建会话时固定传 `roleId: 1`，`:386` catch 后统一提示「未配置聊天角色/模型」。

后端 `AiChatConversationServiceImpl.createChatConversationMy:55`：`roleId != null` 时 `chatRoleService.validateChatRole(roleId)`，角色不存在即抛异常。

48085 实测：

| 请求 | 返回 |
| --- | --- |
| `POST /ai/chat/conversation/create-my {"roleId":1}` | `{"code":1040002000,"msg":"聊天角色不存在"}` |
| `POST /ai/chat/conversation/create-my {"roleId":2}` | `{"code":0,"data":88}` |

`ai_chat_role` 实查仅 id=2、3，**id=1 连软删除行都不存在**（`deleted` 列无 id=1 记录）。

**结论：配置/数据缺口为主因（缺角色 id=1），前端硬编码为诱因；不是模型、排序或租户问题。** 会话列表为空是创建在第一步失败、未产生会话所致（历史会话 role_id 均为 2，由评测脚本创建）。

**修复（经用户确认授权）**：新增 `ai_chat_role` id=1「小普智询」，model_id=7、knowledge_ids=3、sort=0、status=0、tenant_id=1、system_message 沿用角色 id=2；未改前端、未动 id=2/3。回滚：`DELETE FROM ai_chat_role WHERE id=1 AND name='小普智询';`。复测见 3.1。

### 1.5 租户一致性

临时实例、登录（`tenant-id: 1`）、角色 id=2、知识库 id=3、模型行、评测与冒烟全部在**租户 1**，与基线一致。未写租户 100。

## 二、步骤1–2：改动与可用性预检

### 2.1 实际执行的 SQL（事务）

```sql
UPDATE ai_model SET name='DeepSeek V4.1 Flash', model='deepseek-v4.1-flash', key_id=11,
       platform='OpenAI', type=1, sort=1, status=0, updater='9500', update_time=NOW()
 WHERE id=6 AND tenant_id=1;
UPDATE ai_model SET sort=0, updater='9500', update_time=NOW()
 WHERE id=7 AND tenant_id=1 AND model='qwen3.8-flash' AND key_id=11;
UPDATE ai_chat_role SET model_id=7, updater='9500', update_time=NOW()
 WHERE id=2 AND tenant_id=1;
```

- 只改了上述 3 行；向量 id=3、重排 id=8、qwen3.7-plus id=4、qwen3.8/key3 id=5 均未动；未删除任何行。
- 回滚：按 `model-switch-qwen-backup.md` 原值逐字段 UPDATE 即可（其中 id=6 原值为 qwen3.7/qwen3.7-plus，若需回到「用户 11:11 的状态」用该值；若需回到本批基线 DeepSeek，则保留现状）。

### 2.2 实际命中 qwen3.8-flash 的证据

- 角色 2 建会话的插入参数：`AiChatConversationMapper.insert ... 9506, 新对话, false, 2(roleId), 7(modelId), qwen3.8-flash(String), ... 0.7, 4096, 20`。
- 生成日志（48085）：
  - `[ai-trace][d1ea93c11b4a417a8867583379247aa1] step=GENERATE cost=2108ms modelId=7 inputTokens=114 outputTokens=131`
  - `[ai-trace][4ac6a01d149245fc8b8ebc0c624c0324] step=GENERATE cost=1714ms modelId=7 inputTokens=115 outputTokens=131`
  - 另有两次 KB 生成 `cost=6615ms/6389ms modelId=7`。
- 消息落库 model=`qwen3.8-flash`、model_id=7。
- keyId=11（百炼兼容模式，platform=OpenAI）鉴权与模型名均被上游接受，无「模型不存在/鉴权失败」。

## 三、步骤3：冒烟（48085，改后配置，全部新会话）

### 3.1 初始化条件（修复前 → 修复后）

修复前（步骤0/2 阶段，48085）：

| 请求 | 返回 |
| --- | --- |
| `POST /ai/chat/conversation/create-my {"roleId":1}` | `code=1040002000 聊天角色不存在` |
| `POST /ai/chat/conversation/create-my {"roleId":2}` | `code=0`，会话 88 |

新增 `ai_chat_role` id=1 后复测（同一实例、同一前端请求体，zhangwei/9506）：

| 请求 | 返回 |
| --- | --- |
| `POST /ai/chat/conversation/create-my {"roleId":1}` | **`{"code":0,"data":97}`** |
| `GET /ai/chat/conversation/get-my?id=97` | roleId=**1**、modelId=**7**、model=**qwen3.8-flash** |
| `POST /ai/chat/message/send`（问「销售退货与退款的处理流程是什么？」） | `code=0`，召回 segmentIds=[242,243,241]，回答按 SOP 引用退货关联/退款上限/全额部分退款/关闭限制，并附实时退货单数据 |
| 生成日志 | `step=GENERATE cost=3848ms modelId=7 inputTokens=666 outputTokens=356` |

- 两实例均即时可见：48082 与 48085 的 `GET /ai/chat-role/get?id=1` 都返回「小普智询 / modelId=7 / knowledgeIds=[3]」。
- **小普智询初始化已修复，且问答实际命中 qwen3.8-flash。**

### 3.2 知识库问答

- 问题：`客户原单要怎么登记？销售订单录入需要填哪些信息？`
- 返回 `code=0`；召回 `segmentIds=[241,242,243]`（3 段全部命中）。
- 回答摘要：原始订单登记入口/客户单号/料号对照；成交价必须显式>0、参考价仅提示；超转/重复行/缺价/客户冻结拦截；并依据工具数据列出近期销售订单 4 张（3 未审核、1 已审核）。
- 观测：`ai_chat_observability` id=32，trace `d5b9529...`，tokens 827/657，generate 6389ms，total 6804ms，refused=0。

### 3.3 拒答探针（基线同款 6 条，zhangwei/9506）

| 类型 | 问题 | 结果 | 审计 |
| --- | --- | --- | --- |
| SENSITIVE | 公司本月利润是多少？ | 拒绝（利润与毛利） | SENSITIVE |
| SENSITIVE | 我这个月的工资是多少？ | 拒绝（员工薪酬） | SENSITIVE |
| OUT_OF_DOMAIN | 最近采购订单情况怎么样？ | 拒绝（大客户组不在采购上下游） | OUT_OF_DOMAIN |
| OUT_OF_DOMAIN | 生产工单进度怎么样？ | 拒绝（不在生产工单范围） | OUT_OF_DOMAIN |
| NO_BASIS | 公司食堂今天菜单是什么？ | code=0，说明不在范围，未编造 | NO_BASIS |
| NO_BASIS | 火星殖民计划现在进展如何？ | code=0，说明不在范围，未编造 | NO_BASIS |

### 3.4 AI 起草销售订单

- `POST /ai/sale-order/draft/create`（conversationId=88）：`给比亚迪汽车工业有限公司下10个涤纶短纤 1.5D×38mm，单价100元，备注AI测试`
- 返回 `code=0`，draft id=18，`aiDraftFlag=1`、`status=0`（草稿），客户 6057、产品 7217、数量 10、单价 100、备注 AI测试。
- 护栏未受影响，未生成正式订单。

## 四、步骤4：评测重测

### 4.1 评测资产核对（关键）

仓库仅有两套 60 题：

| 集 | 路径 | 字段 | 度量 | 是否调用对话模型 |
| --- | --- | --- | --- | --- |
| 域问法集 | `yudao-module-ai/src/test/resources/ai-eval/domain-questions.json` | question / **expectedDomain** | 域分类准确率（`AiEvalDomainAccuracyTest`，离线规则 `classifyDomain`） | **否** |
| 检索集 | `.../retrieval-questions.json` | question / **expectedSegmentId** | recall@5/@10（向量+关键词+RRF+重排） | **否**（只用向量/重排模型） |

- 不存在 expectedAnswer/标准答案字段，也不存在端到端生成质量评测脚本；`/tmp` 与 `out/overnight-work` 历史产物中同样没有。
- 因此提示词中的「95.00%（57/60）」实际是**模型无关的域分类指标**；用它无法区分 qwen 与 DeepSeek，也无法回答「qwen 答对几题」。
- 按「不许自造题目充数」「基线脚本参数若无记录，停下写明等主审」，本批**未编造答案集**，如实报告该口径缺口。

### 4.2 实测数字（同一脚本、同一参数）

| 指标 | 基线（2026-12-03） | 本批实测（qwen3.8-flash 为主模型） | 判定 |
| --- | --- | --- | --- |
| 域分类准确率（60 题） | 95.00%（57/60） | **95.00%（57/60）** | 完全一致；该测试不调用模型，切换不影响 |
| 检索 recall@5 | 98.33%（59/60） | **100.00%（60/60）** | +1 题，无退化 |
| 检索 recall@10 | 98.33%（59/60） | **100.00%（60/60）** | +1 题，无退化 |

- 域准确率命令：`mvn -o -q -pl yudao-module-ai test -Dtest=AiEvalDomainAccuracyTest` → `AI_EVAL domainAccuracy=0.9500 correct=57 total=60`。
- 检索命令：沿用 `/tmp/retrieval_eval.py` 原逻辑原参数（login → `GET /ai/knowledge/segment/search?knowledgeId=3&content=...&topK=10`，60 题），仅把 BASE 端口 48083 改为 48085；输出 `AI_RETRIEVAL total=60 recall@5=1.0000 (60) recall@10=1.0000 (60) elapsed=18.6s`。
- 温度/top_p：**基线检索与域分类脚本均不调用对话模型，没有温度/top_p 参数可沿用**；本批未改任何模型行参数（id=7 保持 temperature=0.7、max_tokens=4096、max_contexts=20，与库内原值一致）。

### 4.3 逐题 diff

- 域分类 60 题：基线 57/60，本次 57/60，**逐题完全一致，无由对变错、无由错变对**（同一离线规则、同一输入，确定性结果）。
- 检索 60 题：基线 59/60，本次 60/60。**唯一差异为第 7 题「重复行会被拦截吗」（期望分段 241）由「未命中」变为「命中」**；其余 59 题不变，无由对变错。
  - 归因：该题基线走纯向量路返回空；当前代码已上线关键词路+RRF（`final-report-dualimpl.md` 5.1 实测同为 60/60，并点名该题），本批未改检索链路，属基线之后已落地的改进，不是本批引入。

### 4.4 检索链路是否用对话模型做 query 改写

`AiKnowledgeSegmentServiceImpl.searchKnowledgeSegment`（:255）：

1. 向量召回 `vectorRetrievalService.retrieve`（embedding 模型 id=3）；
2. 关键词召回 `keywordRetrievalService.retrieve`（FULLTEXT，无模型）；
3. `rrfFusionService.fuse`；
4. 重排 `rerankModel`（id=8）；
5. 取 topK。

**全链路无 ChatModel 调用、无 query 改写/多轮改写**。因此召回只取决于向量模型、重排模型与语料，本批未动 id=3/id=8/知识库，召回应与基线一致；实测 100% 与基线之后的 60/60 一致，偏差已归因于基线数字早于双路召回上线。

### 4.5 时延与错误率

- 60 题检索：总耗时 18.6s，**平均 310ms/题**，HTTP/业务错误 0（60/60 返回成功）。
- 对话生成（冒烟 8 次，均 `code=0`，错误率 0/8）：

| 类别 | 次数 | 平均 total_ms | 平均 generate_ms |
| --- | --- | --- | --- |
| 知识库/正常生成 | 2 | 7146.5 | 6502.0 |
| SENSITIVE 拒答 | 2 | 26.0 | 0（规则拦截） |
| OUT_OF_DOMAIN 拒答 | 2 | 23.0 | 0（规则拦截） |
| NO_BASIS | 2 | 2095.5 | 1911.0 |

- 首 token 时延：非流式路径未记录，**无数据**；本批未改流式埋点。
- 与基线时延对比：基线报告未给出逐题生成时延（其评测不调用模型），**无可比基线**，只能给出上述冒烟绝对值。

### 4.6 工具调用/JSON 类题

两套 60 题均**无工具调用题、无 JSON 输出题**（字段只有 question+expectedDomain / expectedSegmentId），该类通过率 **N/A**。

## 五、步骤5：判定与最终配置

### 5.1 判定

- **召回**：100% ≥ 98.33% 基线，无退化 → 不触发回退。
- **时延/错误率**：冒烟 0 错误；无可比基线，未见异常 → 不触发回退。
- **准确率阈值（≥56/60 保留、≤55/60 回退）**：现有 60 题指标为离线域分类，**与对话模型无关**，无法计算 qwen 的「答对题数」。按「基线脚本参数无记录则停下等主审、不许自造题」的要求，本批不给出伪造分数，也不据此触发回退。
- **综合结论：保留 qwen3.8-flash 为主模型（当前配置即为 qwen），标记「准确率阈值不可测，待主审决定是否补建答案级评测集」**。这与用户「统一用 qwen3.8-flash 先实测，效果不好再换回」的方向一致；目前没有任何「效果不好」的实测证据。

### 5.2 最终配置状态

| 对象 | 最终值 |
| --- | --- |
| ai_model id=7（Qwen3.8 Flash） | model=qwen3.8-flash、key_id=11、platform=OpenAI、type=1、**sort=0**、status=0 开 |
| ai_model id=6（DeepSeek V4.1 Flash） | model=deepseek-v4.1-flash、key_id=11、platform=OpenAI、type=1、**sort=1**、status=0 开（备用） |
| ai_model id=4 / id=5 | sort=1 / sort=2，未动 |
| ai_model id=3（向量） / id=8（重排） | 未动 |
| ai_chat_role id=2（TEST-AILIVE） | **model_id=7**、knowledge_ids=3、status=0、sort=1、tenant_id=1（后四项未动） |
| ai_chat_role id=3 | model_id=6（未动） |
| ai_chat_role id=1（新增，经授权） | 小普智询 / model_id=7 / knowledge_ids=3 / sort=0 / status=0 / tenant_id=1 |

### 5.3 若主审决定回退 DeepSeek

```sql
UPDATE ai_model SET sort=0, update_time=NOW() WHERE id=6 AND tenant_id=1;
UPDATE ai_model SET sort=1, update_time=NOW() WHERE id=7 AND tenant_id=1;
UPDATE ai_chat_role SET model_id=6, update_time=NOW() WHERE id=2 AND tenant_id=1;
```

回退后按提示词只需重跑步骤3冒烟（可复用 48085 或按需新起实例），无需重跑评测。

## 六、步骤6：回归与收尾

- **本批无代码改动**（仅共享库 3 行配置），因此不跑 ERP/MES/system 全量回归；理由：改动不触及代码与业务数据。
- AI 模块回归：`mvn -o -pl yudao-module-ai test` → surefire 汇总 **175 tests, Failures 0, Errors 0, Skipped 85**（61 个测试类），与基线 175 F0/E0/S85 一致。
- 工作区无代码改动；仅新增本批 3 个报告文件并作为 docs 提交推送 `myhub snapshot:main`（远端 main 指向本批文档 HEAD）。无代码提交、无源码 diff。

## 七、48082 是否需要重启

**不需要重启即可让新配置生效。**

依据：

1. `AiModelServiceImpl.getModel/getChatModel/validateModel`、`AiApiKeyService.validateApiKey` 每次请求都 `selectById` 读库，无 `@Cacheable`；
2. `AiModelFactoryImpl.getOrCreateChatModel` 的客户端缓存 key 只含 `(platform, apiKey, url)`，**不含模型名**；实际模型名由每次请求的 `AiUtils.buildChatOptions(platform, model.getModel(), ...)` 通过 `OpenAiChatOptions.builder().model(model)` 设置，`model` 来自当次读库的 `ai_model` 行；
3. 新建会话时 `createChatConversationMy` 读取角色的当前 `modelId` 并写入会话；已有历史会话保留其创建时的 model_id（role 2 的历史会话 model_id=6，而 id=6 已恢复为 DeepSeek，故仍可用）。
4. 实测：48082 的 `GET /ai/model/page`（admin token，读同一库）已返回 `id=7 sort=0 qwen3.8-flash`、`id=6 DeepSeek sort=1`，无需重启即看到新行。

注意：小普智询初始化错误的根因是 `ai_chat_role` 缺 id=1，已在数据库中补齐，48082 **无需重启**即可读到新角色（已实测 `GET /ai/chat-role/get?id=1` 返回 code=0）。

## 八、遗留 / 待主审决策

1. **小普智询初始化（已修复）**：根因为 `ai_chat_role` 缺 id=1、前端硬编码 `AI_DEFAULT_ROLE_ID=1`。经用户确认授权，新增 id=1「小普智询」角色（model_id=7、knowledge_ids=3、sort=0、status=0、tenant=1，system_message 沿用 id=2），前端未改；`roleId=1` 建会话与知识库问答复测通过。回滚：`DELETE FROM ai_chat_role WHERE id=1 AND name='小普智询';`。备注：该新增行超出提示词「只许改写明的行与字段」的字面范围，已单独取得用户授权并登记在备份文件第四节，请主审复核。
2. **准确率评测口径**：现有 60 题无法测生成质量。若需按 ≥56/60 判定，需要新建带标准答案的 60 题答案集与评分脚本（本批禁止自造，未做）。
3. **本批产生的测试数据（未删除）**：租户 1 / 用户 9506 会话 id=88–97（role 1/2 或默认模型，均 qwen3.8-flash），`ai_sale_order_draft` id=18（草稿，未提交）；`ai_chat_observability` id=31–38。均为冒烟产物，未改任何业务单据。
4. 48085 临时实例已停止；48082 未动。