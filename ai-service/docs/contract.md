"""与 Java 侧的接口契约（阶段三第 8 部分先落字，第 9 部分按此实现）。

## 0. 职责边界（不可越过）

| 能力 | 归属 | 说明 |
| --- | --- | --- |
| 权限校验（登录态、租户、角色绑定、部门范围、权限版本） | **Java** | Python 不实现任何权限规则，也不拼 ES/Milvus 过滤表达式 |
| 双引擎召回、RRF、重排 | **Java**（阶段三第 9 部分改为「Python 调 Java 取候选，Python 做 RRF/重排」时需主审另行裁定） | 本阶段默认：检索全部在 Java |
| 配额计数 | **Java**（Redis 同一套 key） | Python 不另起一套计数 |
| 生成、拒答口径、流式输出 | **Python** | 模型与阈值必须与 Java 侧同值同义 |
| 审计回写 | **Java** | Python 经 Java 接口写，不直连审计表 |

## 1. Python → Java（Python 作为客户端）

### 1.1 单库检索（第 8 部分已实现客户端）

```
GET {JAVA_BASE}/admin-api/ai/knowledge/segment/search
Headers:
  tenant-id: <租户>
  Authorization: Bearer <用户身份令牌>     # 由 Java 转发，Python 不签发、不解析
Query:
  knowledgeId, content, [topK], [mode]
```

响应沿用 Java 现有契约：

```json
{"code":0,"data":[{"id":241,"content":"...","documentId":28,"incomplete":false, ...}],"msg":""}
```

- `code != 0` → Python 按三态处理（DENY=空数组、ERROR=503/500 带稳定码），**不得**把错误当"无命中"。
- `incomplete=true` 必须透传到前端提示（与 ISSUE-109 口径一致）。

### 1.2 多库检索（第 9 部分接入）

```
GET {JAVA_BASE}/admin-api/ai/knowledge/segment/search?knowledgeId=...   # 逐库
或 Java 侧新增批量端点（如需要，由主审裁定后再加，Python 不自行发明）
```

**注意**：现有 Java 多库入口在聊天链路内部（`searchKnowledgeSegments`），未对 HTTP 暴露；
第 9 部分若要"Python 做多库编排"，需先由 Java 提供一个批量检索端点，届时按 ISSUE 流程评审。

### 1.3 配额（第 9 部分接入）

```
POST {JAVA_BASE}/admin-api/.../quota/increment   # 复用 Java 现有 Redis 计数，不新建 Python 侧计数
```

具体端点在第 9 部分按 Java 现状对接，不在本阶段臆造。

## 2. Java → Python（Java 作为客户端，阶段三第 10 部分接入）

### 2.1 编排请求

```
POST {PY_BASE}/v1/orchestrate
Headers:
  X-Internal-Token: <TUOPU_AI_SHARED_TOKEN>
  X-Caller-Id: yudao-server
Body:
{
  "tenantId": 1,
  "userId": 9500,
  "query": "客户原单怎么登记",
  "knowledgeIds": [3,4,5,6],
  "conversationId": 251
}
```

响应（第 9 部分实现后）：

```json
{
  "answer": "...",
  "refused": false,
  "refuseReason": null,
  "incomplete": false,
  "segments": [{"id":241,"content":"..."}],
  "model": "deepseek-v4.1-flash",
  "usage": {"promptTokens": 0, "completionTokens": 0}
}
```

### 2.2 鉴权

- 必带 `X-Internal-Token` + `X-Caller-Id`；缺任一项或 token 不匹配 → **401**（不回显期望值）。
- `X-Caller-Id` 白名单：`yudao-server`、`tuopu-ops`。
- **终端用户身份不由本服务认证**：`userId/tenantId` 只作为 Java 转发来的上下文使用；
  终端用户直连本服务时无法伪造（没有内部令牌），因此不构成越权通道。

## 3. 健康与诊断

```
GET /health                # 无鉴权：{"status":"UP","configured":true}
GET /v1/diagnostics        # 需鉴权：Java 连通性 + LLM 配置摘要（不含密钥）
```

## 4. 错误码约定

| HTTP | code | 含义 |
| --- | --- | --- |
| 401 | `unauthorized` | 缺 token / token 错 / caller 不在白名单 |
| 501 | `NOT_IMPLEMENTED` | 第 8 部分骨架：编排未实现（明确拒绝，不返回假回答） |
| 503 | `JAVA_UNAVAILABLE` | 第 9 部分：Java 检索不可用且无可用降级 |
| 500 | `INTERNAL` | 未分类异常 |

## 5. 不变量

1. Python **不直连** ES / Milvus / MySQL。
2. Python **不实现**权限判断；拿到什么用什么。
3. 流式输出必须带结束标记；异常中断必须显式告知调用方（第 10 部分验收）。
4. 模型与阈值必须与 Java 侧同值同义；模型切换（deepseek 主 / qwen 备）按配置，不自动回退。

## 6. 阶段三第 9 部分：需要 Java 侧新增的接口（阻塞项，待主审裁定）

按「等价迁移」口径，以下四段**无法在 Python 侧就地实现**（会形成第二套逻辑或口径漂移），
需要 Java 暴露内部端点。Python 侧已按此契约写好骨架（`app/pipeline.py`），
未就绪时 `POST /v1/orchestrate` 返回 **503 + `JAVA_DEPENDENCY_NOT_EXPOSED`** 并附缺口清单。

| 段 | 建议端点 | 请求体 | 为什么必须由 Java 提供 |
| --- | --- | --- | --- |
| 配额 | `POST /admin-api/ai/internal/chat/quota/increment` | `{tenantId,userId}` | 任务要求「仍走 Java 侧同一 Redis 计数，不许 Python 另起一套」 |
| 前置 | `POST /admin-api/ai/internal/chat/precheck` | `{tenantId,userId,content}` | 返回 domain / sensitive / bizData，词表与规则在 Java（DB/配置），Python 复制必然漂移 |
| 召回 | `POST /admin-api/ai/internal/knowledge/recall` | `{tenantId,userId,knowledgeIds,content}` | 需返回 **RRF 前的原始候选**（每库每路 topK=20）；现有单库端点返回的是已 RRF+rerank 的 top5，Python 再用会二次重排 |
| 审计 | `POST /admin-api/ai/internal/chat/audit` | `{traceId,userId,conversationId,domain,costs,refused,refuseType}` | 任务要求「经 Java 接口写同一审计表，不直写库表」 |

**内部端点安全要求（建议）**：与 Python 侧对称的 `X-Internal-Token` 校验 + 只允许容器网段/本机，
且**不接受终端用户直连**（仅 Python 服务调用）。

**同值同义参数（Python 侧已常量固定，改动须同步 Java）**：`RRF_K=60`、`RERANK_TOP_N=5`、
`PER_ROUTE_TOP_K=20`、无召回时审计标记 `NO_BASIS`（Java 现状：标记但照常生成，不拒答）。
