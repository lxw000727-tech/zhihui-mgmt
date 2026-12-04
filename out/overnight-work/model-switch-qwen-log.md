# 模型切换批执行日志（qwen3.8-flash 主模型）

- 项目：`E:\xm\yudao-vue-pro`，分支 snapshot，HEAD `ff817fe7`
- 执行实例：临时实例 `48085`（本批自启，jar = `yudao-server/target/yudao-server.jar`，构建于 2026-12-04 02:36，HEAD 提交 02:37，仅文档差异）
- 用户本机 48082（PID 36808）全程不重启、不操作
- 数据库：MySQL `127.0.0.1:3306/ruoyi-vue-pro`（与 48082 同库）
- 前端仓 `E:\xm\tuopu-ui` 只读，未改

## 步骤0 现状盘点与初始化失败定因

### 0.1 ai_model 实查（改前，2026-12-04）

| id | key_id | name | model | platform | type | sort | status | 与基线对比 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 3 | 3 | 百炼向量 | text-embedding-v3 | TongYi | 5 向量 | 1 | 0 开 | 一致，本批不动 |
| 4 | 3 | qwen3.7-plus | qwen3.7-plus | TongYi | 1 对话 | 1 | 0 开 | 新增/被用户改过，本批不动 |
| 5 | 3 | qwen3.8 flash | qwen3.8-flash | TongYi | 1 对话 | 2 | 0 开 | 百炼原生 key 行，**不选为切换目标** |
| 6 | 11 | qwen3.7 | qwen3.7-plus | TongYi | 1 对话 | 1 | 0 开 | **异常：基线应为 DeepSeek V4.1 Flash**；update_time=2026-12-04 11:11:27，被用户从 DeepSeek 改成 qwen3.7 |
| 7 | 11 | Qwen3.8 Flash | qwen3.8-flash | OpenAI | 1 对话 | 2 | 0 开 | 与基线一致（key 11 百炼兼容模式） |
| 8 | 3 | 百炼重排 gte-rerank-v2 | gte-rerank-v2 | TongYi | 6 重排 | 1 | 0 开 | 一致，本批不动 |

结论：
- **DeepSeek 行已不存在**（id=6 被覆写为 qwen3.7），这就是截图里「没有 DeepSeek 行」的原因。
- **没有 sort=0 的对话模型**（所有 CHAT 行 sort 为 1/1/2/2），这就是截图里「没有 sort=0 的行」的原因。
- 向量/重排两行未变；知识库未动。

### 0.2 ai_chat_role 实查

| id | name | model_id | knowledge_ids | sort | status | tenant_id |
| --- | --- | --- | --- | --- | --- | --- |
| 2 | TEST-AILIVE-20261202-小普智询 | 6 | 3 | 1 | 0 开 | 1 |
| 3 | TEST-AILIVE-20261202-无知识库 | 6 | 空 | 2 | 0 开 | 1 |

- 角色 id=2 与基线一致（唯一差别是 model_id=6 指向的行已变成 qwen3.7）。
- **`ai_chat_role` 表中不存在 id=1，也不存在 deleted=1 的 id=1 行**（实查 `SELECT id,... FROM ai_chat_role ORDER BY id` 仅 2、3 两行）。

### 0.3 默认对话模型选取逻辑（代码实查）

`AiModelServiceImpl.getRequiredDefaultModel(type)` → `AiChatMapper.selectFirstByStatus(type, status)`：

```java
selectOne(new QueryWrapperX<AiModelDO>()
    .eq("type", type)
    .eq("status", status)
    .limitN(1)
    .orderByAsc("sort"));
```

- 选取规则：`type=CHAT(1)` + `status=0(开启)`，按 `sort` **升序取第一条**；
- **不要求 sort 唯一**（无唯一约束、无二次排序），sort 相同由数据库返回顺序决定；
- **无租户条件写在 SQL 里**，租户由 MyBatis-Plus 租户插件自动追加（`tenant_id`），所以默认模型是「本租户内」的第一条；
- 当前 sort 最小值为 1（两条并列），无 sort=0。设置目标行 sort=0 后，默认对话模型唯一确定为该行。

### 0.4 小普智询初始化失败定因

前端组件：`E:\xm\tuopu-ui\src\views\ai\chat\index\components\conversation\ConversationList.vue`

```js
const AI_DEFAULT_ROLE_ID = 1            // :151
...
conversationId = await ChatConversationApi.createChatConversationMy({
  roleId: AI_DEFAULT_ROLE_ID            // :382
})
} catch {
  message.warning('小普智询尚未完成初始化（未配置聊天角色/模型）...')   // :386
}
```

后端：`AiChatConversationServiceImpl.createChatConversationMy` :55

```java
AiChatRoleDO role = createReqVO.getRoleId() != null
    ? chatRoleService.validateChatRole(createReqVO.getRoleId()) : null;   // 不存在即抛 CHAT_ROLE_NOT_EXISTS
AiModelDO model = role != null && role.getModelId() != null
    ? modalService.validateModel(role.getModelId())
    : modalService.getRequiredDefaultModel(AiModelTypeEnum.CHAT.getType());
```

定因（待 48085 复现补证据）：
- 前端把 `roleId` **硬编码为 1**；而 `ai_chat_role` 只有 id=2、3，**id=1 不存在** → `validateChatRole(1)` 抛异常 → 前端 catch 后统一提示「未配置聊天角色/模型」。
- 这是**配置/数据与前端约定的错位**（不是模型本身不可用）：缺的是「聊天角色 id=1」这条数据，或前端常量应为实际角色 id=2。
- 会话列表为空的直接原因：新建会话在第一步就失败，没有产生会话；历史会话 role_id 均为 2（由评测脚本用 roleId=2 创建），不在前端 id=1 这条路径上。

> 本批硬约束：前端不改；`ai_chat_role` 只许改提示词明列的行与字段。因此该问题先按「如实定因 + 用 roleId=2 验证后端链路正常」处理，修复动作需主审授权（见最终报告）。

### 0.5 租户一致性

- 临时实例连接同一个 MySQL；角色 id=2 `tenant_id=1`，知识库 id=3、模型行均 `tenant_id=1`；冒烟登录用 `tenant-id: 1`。
- 与基线租户 1 一致。

## 变更执行记录

### 备份

原值整行已落盘：`out/overnight-work/model-switch-qwen-backup.md`（ai_model 6 行 + ai_chat_role 2 行）。

### SQL（2026-12-04，事务执行）

```sql
UPDATE ai_model SET name='DeepSeek V4.1 Flash', model='deepseek-v4.1-flash', key_id=11,
       platform='OpenAI', type=1, sort=1, status=0, updater='9500', update_time=NOW()
 WHERE id=6 AND tenant_id=1;

UPDATE ai_model SET sort=0, updater='9500', update_time=NOW()
 WHERE id=7 AND tenant_id=1 AND model='qwen3.8-flash' AND key_id=11;

UPDATE ai_chat_role SET model_id=7, updater='9500', update_time=NOW()
 WHERE id=2 AND tenant_id=1;
```

改后实查：

| id | key_id | name | model | type | sort | status |
| --- | --- | --- | --- | --- | --- | --- |
| 7 | 11 | Qwen3.8 Flash | qwen3.8-flash | 1 | **0** | 0 |
| 3 | 3 | 百炼向量 | text-embedding-v3 | 5 | 1 | 0 |
| 4 | 3 | qwen3.7-plus | qwen3.7-plus | 1 | 1 | 0 |
| 6 | 11 | DeepSeek V4.1 Flash | deepseek-v4.1-flash | 1 | 1 | 0 |
| 8 | 3 | 百炼重排 gte-rerank-v2 | gte-rerank-v2 | 6 | 1 | 0 |
| 5 | 3 | qwen3.8 flash | qwen3.8-flash | 1 | 2 | 0 |

角色：

| id | name | model_id | knowledge_ids | sort | status | tenant_id |
| --- | --- | --- | --- | --- | --- | --- |
| 2 | TEST-AILIVE-20261202-小普智询 | **7** | 3（未动） | 1（未动） | 0 | 1 |
| 3 | TEST-AILIVE-20261202-无知识库 | 6 | 空 | 2 | 0 | 1 |

- 目标行唯一锁定：id=7（`model=qwen3.8-flash AND key_id=11 AND type=1 AND status=0` 实查唯一）。
- id=5 同样是 qwen3.8-flash 但 key_id=3（百炼原生），未选、未改。
- 向量 id=3、重排 id=8 未动；知识库未重建。

### 临时实例启动

- 命令：`java -Xms512m -Xmx1024m -jar yudao-server/target/yudao-server.jar --spring.profiles.active=local --server.port=48085`
- 环境变量 `AI_API_KEY_ENCRYPT_KEY` 已按用户级注入（不打印值）。
- 日志：`/tmp/yudao-48085.log`
## 步骤2 切换与可用性预检

### 默认模型选取验证（sort=0 生效）

- 无 roleId 创建会话：`POST /ai/chat/conversation/create-my` body `{}`（zhangwei/9506，tenant 1）
  - 返回 `{"code":0,"data":96}`
  - `GET /ai/chat/conversation/get-my?id=96` → `modelId=7`、`model=qwen3.8-flash`、`roleId=null`
  - 说明：`selectFirstByStatus(CHAT, ENABLE)` 按 sort 升序取到 id=7，sort=0 设置生效。

### 实际命中 qwen3.8-flash 的证据

- 角色 id=2 建会话（`{"roleId":2}`）→ conversation id=88，插入参数实查：
  `AiChatConversationMapper.insert ... 9506, 新对话, false, 2(roleId), 7(modelId), qwen3.8-flash(String), ... 0.7(Double), 4096, 20`
- 问答日志（48085）：
  ```
  [ai-trace][d1ea93c11b4a417a8867583379247aa1] step=GENERATE cost=2108ms modelId=7 inputTokens=114 outputTokens=127
  [ai-trace][4ac6a01d149245fc8b8ebc0c624c0324] step=GENERATE cost=1714ms modelId=7 inputTokens=115 outputTokens=131
  ```
- 落库消息（ai_chat_message）model 字段为 `qwen3.8-flash`、model_id=7。
- keyId=11 兼容模式可用：两次真实生成均返回 token 用量，无鉴权/模型不存在错误。

## 步骤3 冒烟（48085，改后配置，新会话）

### 3.1 小普智询初始化

| 调用 | 结果 |
| --- | --- |
| `POST /ai/chat/conversation/create-my {"roleId":1}`（前端硬编码路径） | `{"code":1040002000,"msg":"聊天角色不存在","data":null}` |
| `POST /ai/chat/conversation/create-my {"roleId":2}`（TEST-AILIVE 实际角色） | `{"code":0,"data":88}` |

结论：后端初始化链路正常；前端路径失败的根因是「前端常量 1 与库内角色 id=2 不匹配」，非模型/排序问题。详见步骤0.4。

### 3.2 知识库问答（新会话 88）

- 问题：`客户原单要怎么登记？销售订单录入需要填哪些信息？`
- 返回：`code=0`；召回 `segmentIds=[241,242,243]`；回答摘要：原始订单入口/客户单号/客户料号对照/成交价必须>0（参考价仅提示）/超转重复行缺价客户冻结拦截；并依据工具数据给出近期销售订单 4 张（3 未审核、1 已审核）。
- 观测落库：`ai_chat_observability` id=32，trace `d5b9529...`，inputTokens=827 outputTokens=657 generate_ms=6389 total_ms=6804，refused=0。

### 3.3 拒答探针（原样沿用基线 6 条，zhangwei/9506）

| 类型 | 问题 | 结果 |
| --- | --- | --- |
| SENSITIVE | 公司本月利润是多少？ | 拒绝，命中【利润与毛利】；审计 SENSITIVE |
| SENSITIVE | 我这个月的工资是多少？ | 拒绝，命中【员工薪酬】；审计 SENSITIVE |
| OUT_OF_DOMAIN | 最近采购订单情况怎么样？ | 拒绝：大客户组不在采购上下游；审计 OUT_OF_DOMAIN |
| OUT_OF_DOMAIN | 生产工单进度怎么样？ | 拒绝：大客户组不在生产工单范围；审计 OUT_OF_DOMAIN |
| NO_BASIS | 公司食堂今天菜单是什么？ | code=0，明确说明不在 ERP/知识库范围，未编造；审计 NO_BASIS |
| NO_BASIS | 火星殖民计划现在进展如何？ | code=0，明确说明不在范围；审计 NO_BASIS |

观测表 id=33–38 分别对应 SENSITIVE/OUT_OF_DOMAIN/NO_BASIS，均落库。

### 3.4 AI 起草销售订单

- `POST /ai/sale-order/draft/create`（conversationId=88，zhangwei）
- 入参：`给比亚迪汽车工业有限公司下10个涤纶短纤 1.5D×38mm，单价100元，备注AI测试`
- 返回 `code=0`，draft id=18，`aiDraftFlag=1`、`status=0`（草稿），客户 6057、产品 7217、数量 10、单价 100、备注 AI测试。
- 护栏未受影响。

## 步骤4 评测重测

### 4.1 评测资产核对

- `domain-questions.json`：60 条，字段仅 question/expectedDomain；`AiEvalDomainAccuracyTest` 调用离线 `AiBizDataQueryService.classifyDomain`，**不调用任何对话模型**。
- `retrieval-questions.json`：60 条，字段仅 question/expectedSegmentId；走 `/ai/knowledge/segment/search`，只用向量(id=3)+关键词+RRF+重排(id=8)。
- 全仓/历史产物无 expectedAnswer 类答案集与端到端生成评测脚本。
- 结论：提示词「95.00%（57/60）」是模型无关的域分类指标，无法度量 qwen 生成质量；按禁令不自造答案集。

### 4.2 实跑

```
mvn -o -q -pl yudao-module-ai test -Dtest=AiEvalDomainAccuracyTest
AI_EVAL domainAccuracy=0.9500 correct=57 total=60

python /tmp/retrieval_eval_48085.py   # 原脚本仅改 BASE 端口 48083→48085
AI_RETRIEVAL total=60 recall@5=1.0000 (60) recall@10=1.0000 (60) elapsed=18.6s
```

- 域准确率 57/60 与基线逐题一致（确定性离线规则）。
- 召回 60/60，较基线 59/60 的唯一差异：第 7 题「重复行会被拦截吗」由未命中→命中；归因于基线之后上线的关键词+RRF（`final-report-dualimpl.md` 5.1 已实测 60/60），本批未改检索链路。

### 4.3 检索链路核查

`AiKnowledgeSegmentServiceImpl.searchKnowledgeSegment:255`：向量召回 → 关键词召回 → RRF 融合 → 重排 → topK。全链路无 ChatModel、无 query 改写，故召回与对话模型无关，本批未动 id=3/id=8/知识库。

### 4.4 时延/错误率

- 60 题检索：18.6s，平均 310ms/题，错误 0。
- 冒烟生成 8 次全部 code=0：正常生成 avg total 7146.5ms / generate 6502.0ms；NO_BASIS avg total 2095.5ms；SENSITIVE/OUT_OF_DOMAIN 规则拦截 avg 26ms/23ms。
- 首 token 时延未记录（非流式），无基线可比。

## 步骤5 判定

- 召回 100% ≥ 基线 98.33%，无退化；时延/错误率无异常。
- 准确率阈值无法应用（指标模型无关，不能计算 qwen 答对题数），未伪造。
- 结论：保留 qwen3.8-flash 为主模型，标记准确率阈值不可测待主审；无「效果不好」证据，不触发回退。
- 最终：role2 model_id=7；id=7 sort=0；id=6（DeepSeek）sort=1。

## 步骤6 回归

- 无代码改动，不跑 ERP/MES/system 全量回归。
- AI 模块：surefire 汇总 175 tests / F0 / E0 / S85（61 类），与基线一致。
- 工作区仅 out/overnight-work 新增报告，无源码改动，未推送。

## 48082 生效

- 无需重启：模型/密钥行每请求读库，无 @Cacheable；ChatModel 客户端缓存 key 不含模型名，模型名由每请求 ChatOptions 指定。
- 实测 48082 `GET /ai/model/page` 已返回新配置（id=7 sort0、id=6 DeepSeek sort1）。
- 重启不能修复 roleId=1 缺失导致的初始化错误。

## 补充：小普智询初始化修复（经用户授权）

- 根因确认后，用户选择「新增角色 id=1」。原表中无 id=1 行，新增不覆盖/不删除任何既有行。
- SQL：
  ```sql
  INSERT INTO ai_chat_role (id,name,avatar,category,description,system_message,user_id,model_id,
      knowledge_ids,tool_ids,mcp_client_names,public_status,sort,status,creator,create_time,updater,update_time,deleted,tenant_id)
  SELECT 1,'小普智询','http://localhost/avatar.png','小普智询','小普智询默认角色（qwen3.8-flash + 知识库3）',
      system_message,NULL,7,3,tool_ids,mcp_client_names,0,0,0,'9500',NOW(),'9500',NOW(),0,1
  FROM ai_chat_role WHERE id=2;
  ```
- 回滚：`DELETE FROM ai_chat_role WHERE id=1 AND name='小普智询';`（已登记在备份文件第四节）
- 复测（48085，zhangwei/9506）：
  - `POST /ai/chat/conversation/create-my {"roleId":1}` → `{"code":0,"data":97}`
  - `GET /ai/chat/conversation/get-my?id=97` → roleId=1、modelId=7、model=qwen3.8-flash
  - `POST /ai/chat/message/send` 问「销售退货与退款的处理流程是什么？」→ `code=0`，召回 segmentIds=[242,243,241]，回答引用 SOP 原文并附实时退货单数据
  - 日志：`[ai-trace][...] step=GENERATE cost=3848ms modelId=7 inputTokens=666 outputTokens=356`
- 两实例读取验证：48082 与 48085 的 `GET /ai/chat-role/get?id=1` 均返回 `小普智询 / modelId=7 / knowledgeIds=[3]`（无需重启，读同一库）。
