# 知识库检索错误映射矩阵

> 本文件由 `RetrievalErrorMatrix.render()` 生成，禁止手改；改码表即改矩阵。

## 三态模型（钉死）

| 状态 | 含义 | 对外表现 | incomplete |
|---|---|---|---|
| ALLOW | 检索成功（部分路 infra 失败但仍有结果也算 ALLOW） | 200 + 命中列表 | 有 infra 失败时为 true，否则 false |
| DENY | 业务否定：权限/版本排除、正常无命中 | 200 + 空数组（reason 只进日志） | false |
| ERROR | infra 故障（全候选失败，或部分失败且无结果）或不变量被破坏 | 503 或 500 + 稳定业务码 | 不返回结果 |

基础设施错误不得降级成业务拒绝；未知异常走框架稳定 INTERNAL（HTTP 500），不落任何否定码。

## 短路顺序

读路径：无登录上下文 → 无租户上下文 → KB 存在性（查询自带 tenant_id）→ 角色绑定 → 部门范围（版本未索引完成 / 无部门 / 部门不在范围）。

写路径：无租户上下文（零查库）→ 入口租户错配（零查库）→ 入参/配置 → KB 存在性（查询自带 tenant_id）→ 部门合法性 → 值未变即止（零写入）→ 写入；UPDATE 影响行数 ≠ 1 或审计写失败整笔回滚。

`KB_NOT_FOUND` 短路不查绑定的前提：上下文租户已建立，且存在性查询本身带 `tenant_id` 条件。

## DENY（否定码命名空间）

| 稳定码 | 触发条件 | HTTP | retryable | 消息键 | 审计动作 | 日志级别 | 副作用预算 |
|---|---|---|---|---|---|---|---|
| `NO_LOGIN_CONTEXT` | 无登录用户 | 200 | 否 | `NOT_LOGIN（框架 401）` | 不写操作日志；召回计数不增；零写入（reason 仅进日志） | WARN | 零查库、零写入、零引擎调用 |
| `NO_TENANT_CONTEXT` | 登录态缺少租户，或变更入口的租户上下文为空 | 200 | 否 | `KB_NO_TENANT_CONTEXT（新增常量）` | 不写操作日志；召回计数不增；零写入（reason 仅进日志） | WARN | 零查库、零写入 |
| `KB_NOT_FOUND` | 库在当前租户不存在（存在性查询自带 tenant_id 条件），读路径命中即短路；对外统一 KB_NOT_FOUND，内部按是否他租户行细分 TENANT_SCOPE_MISS / TRUE_NOT_FOUND | 200 | 否 | `空数组（DENY 不外显消息）` | 不写操作日志；召回计数不增；零写入（reason 仅进日志） | WARN | 读：放行路径 1 次；否定路径 2 次（第 2 次不带 tenant_id，仅用于内部分类）；写：1 次后拒绝；零写入 |
| `TENANT_MISMATCH` | 变更入口：上下文租户 ≠ 入参 tenantId | 200 | 否 | `空数组（DENY 不外显消息）` | 不写操作日志；召回计数不增；零写入（reason 仅进日志） | ERROR | 零查库、零写入、零审计 |
| `ROLE_UNBOUND` | 当前用户的角色未绑定该库（super_admin 跳过此步） | 200 | 否 | `空数组（DENY 不外显消息）` | 不写操作日志；召回计数不增；零写入（reason 仅进日志） | WARN | 读：至多 3 次查询（存在性 1 + super_admin 计数 1 + 绑定 1）；零写入 |
| `PERM_VERSION_MISMATCH` | perm_version ≠ indexed_perm_version，权限变更尚未索引完成，整库 fail-closed 跳过；重索引完成后自动恢复 | 200 | 否 | `空数组（DENY 不外显消息）` | 不写操作日志；召回计数不增；零写入（reason 仅进日志） | WARN | 读：至多 3 + N 次查询（N 为库部门行数）；零写入 |
| `NO_DEPT` | CUSTOM 库要求用户有部门，当前用户无部门 | 200 | 否 | `空数组（DENY 不外显消息）` | 不写操作日志；召回计数不增；零写入（reason 仅进日志） | WARN | 读：至多 3 + N 次查询；零写入 |
| `DEPT_NOT_IN_SCOPE` | CUSTOM 库：用户部门不在库部门范围内 | 200 | 否 | `空数组（DENY 不外显消息）` | 不写操作日志；召回计数不增；零写入（reason 仅进日志） | WARN | 读：至多 3 + N 次查询；零写入 |

否定码外溢（正常检索路径不会出现，兜底映射）：HTTP 403 + 通用 FORBIDDEN，不回显 reason。

## ERROR · infra（infra 码命名空间）

| 稳定码 | 触发条件 | HTTP | retryable | 消息键 | 审计动作 | 日志级别 | 副作用预算 |
|---|---|---|---|---|---|---|---|
| `1040004007` | 下游引擎鉴权失败：HTTP 401/403、gRPC UNAUTHENTICATED 或 PERMISSION_DENIED、Milvus PermissionDenied | 503 | 否 | `ErrorCodeConstants.ENGINE_AUTH_FAILED` | api-access-log（框架自动，code≠0）；不写操作日志；召回计数不增；零业务写入 | ERROR | 零业务写入；召回计数不增；仅框架 api-access-log 记 code≠0 |
| `1040004009` | 响应不可用：JSON 解析/映射失败、其它 4xx、gRPC INVALID_ARGUMENT 类、Milvus Illegal* 类、结果节点结构不合法 | 503 | 否 | `ErrorCodeConstants.ENGINE_BAD_RESPONSE` | api-access-log（框架自动，code≠0）；不写操作日志；召回计数不增；零业务写入 | ERROR | 零业务写入；召回计数不增；仅框架 api-access-log 记 code≠0 |
| `1040004008` | HTTP 200 但响应体缺少结果节点，或引擎返回 null（结果节点存在但为空数组属正常空，不在此列） | 503 | 否 | `ErrorCodeConstants.ENGINE_EMPTY_RESPONSE` | api-access-log（框架自动，code≠0）；不写操作日志；召回计数不增；零业务写入 | ERROR | 零业务写入；召回计数不增；仅框架 api-access-log 记 code≠0 |
| `1040004010` | 检索线程池已满，任务被拒绝（AbortPolicy，不排队） | 503 | 是 | `ErrorCodeConstants.RETRIEVAL_OVERLOADED` | api-access-log（框架自动，code≠0）；不写操作日志；召回计数不增；零业务写入 | WARN | 零业务写入；召回计数不增；仅框架 api-access-log 记 code≠0 |
| `1040004006` | 下游限流：HTTP 429、gRPC RESOURCE_EXHAUSTED、Milvus RateLimit | 503 | 是 | `ErrorCodeConstants.ENGINE_RATE_LIMITED` | api-access-log（框架自动，code≠0）；不写操作日志；召回计数不增；零业务写入 | WARN | 零业务写入；召回计数不增；仅框架 api-access-log 记 code≠0 |
| `1040004005` | 引擎调用抛出超时类型异常（InterruptedIOException/HttpTimeoutException/TimeoutException/QueryTimeoutException/SQLTimeoutException），或 HTTP 408/504、gRPC DEADLINE_EXCEEDED，或检索预算（单库预算 / 总 deadline）耗尽 | 503 | 是 | `ErrorCodeConstants.RETRIEVAL_TIMEOUT` | api-access-log（框架自动，code≠0）；不写操作日志；召回计数不增；零业务写入 | WARN | 零业务写入；召回计数不增；仅框架 api-access-log 记 code≠0 |
| `1040004004` | 连接失败/断连/IO 错误、HTTP 5xx、gRPC UNAVAILABLE 类、DB 资源失败、Redis 连接失败、其它未细分的引擎故障 | 503 | 是 | `ErrorCodeConstants.INFRA_UNAVAILABLE` | api-access-log（框架自动，code≠0）；不写操作日志；召回计数不增；零业务写入 | ERROR | 零业务写入；召回计数不增；仅框架 api-access-log 记 code≠0 |

## ERROR · 不变量（不变量码命名空间）

| 稳定码 | 触发条件 | HTTP | retryable | 消息键 | 审计动作 | 日志级别 | 副作用预算 |
|---|---|---|---|---|---|---|---|
| `DATA_INCONSISTENT` | 数据不一致：主键查出多行、UPDATE 影响行数 ≠ 1、行内租户与查询条件不符、mode=CUSTOM 却无部门行、部门行引用不存在/他租户/停用部门 | 500 | 否 | `ErrorCodeConstants.KB_DATA_INCONSISTENT` | 不写操作日志；零业务写入（写路径整笔回滚） | ERROR | 读：零写入；写：整笔回滚，审计不落 |
| `CONCURRENT_MODIFICATION` | 并发修改：带改前 perm_version 的条件更新影响 0 行，期间已被其它事务修改 | 500 | 否 | `ErrorCodeConstants.KB_DATA_INCONSISTENT` | 不写操作日志；零业务写入（写路径整笔回滚） | ERROR | 读：零写入；写：整笔回滚，审计不落 |
| `CONFIG_INVALID` | 配置或入参不合法：dept_scope_mode 为空或非法、perm_version/indexed_perm_version 缺失、变更入参 mode 或部门非法 | 500 | 否 | `ErrorCodeConstants.KB_CONFIG_INVALID` | 不写操作日志；零业务写入（写路径整笔回滚） | ERROR | 读：零写入；写：整笔回滚，审计不落 |

## 互斥性（分类器验收口径）

- 超时：`InterruptedIOException` / `HttpTimeoutException` / `TimeoutException` / `QueryTimeoutException` / `SQLTimeoutException` ∪ HTTP 408/504 ∪ gRPC `DEADLINE_EXCEEDED` ∪ 预算耗尽
- 限流：HTTP 429 ∪ gRPC `RESOURCE_EXHAUSTED` ∪ Milvus `RateLimit(49)`
- 下游鉴权失败：HTTP 401/403 ∪ gRPC `UNAUTHENTICATED`/`PERMISSION_DENIED` ∪ Milvus `PermissionDenied(3)`（**是 infra**；调用方自身未认证/无权限由 Spring Security 前置处理，不是 infra）
- 空响应：HTTP 2xx 但缺结果节点、引擎返回 null、结果节点存在但为空（空数组属正常空，不在此列）
- 格式错：JSON 解析失败 ∪ 其它 4xx ∪ 请求类 gRPC 码 ∪ Milvus `Illegal*` 类 ∪ 结果缺合法 segmentId
- 不可用：连接/IO/资源失败 ∪ HTTP 5xx（504 归超时）∪ 其它 gRPC 码
- 过载：本服务检索线程池拒绝
- 分类只按异常类型 / HTTP 状态 / gRPC Code / Milvus 状态枚举，**不读 message 字符串**；无法判定返回 null → 上抛走 INTERNAL，不默认落否定码。

## 已知边界

- Spring AI `MilvusVectorStore` 在 search 失败时抛 `RuntimeException("Search failed!", cause)`，SDK 把服务端错误包成裸 `java.lang.Exception` 且只把状态号放在 `R.status`：经 `SimpleVectorStore`/`MilvusVectorStore` 的 Milvus 限流与鉴权失败在异常链上**无类型信号**，当前只能归 `INFRA_UNAVAILABLE`。任务 4 的原生读路径将直接读 `R.getStatus()` 细分（登记 ISSUE-110）。
- ISSUE-106 记录的“code 8”是 Milvus 服务端 merr 码（文本），SDK 枚举里 `RateLimit = 49`；分类器按枚举判定，不解析文本。
