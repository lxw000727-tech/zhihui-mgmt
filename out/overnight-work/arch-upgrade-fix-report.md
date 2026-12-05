# 阶段一欠账修复批 · 执行记录（未完成，门禁未过）

- 时间：2026-12-04 20:40
- 范围：严格按续批 8 项；未进入阶段二
- 结论：**第 1 项只完成表结构与实体字段，权限过滤/双轨/重索引/延迟/专项测试未完成，门禁未过，停止上报。**

## 已完成

### 第 1 项（部分）权限模型地基

- 新增可重跑 SQL：`sql/mysql/upgrade/20261204_kb_permission.sql`
  - `ai_knowledge` 增加 `dept_scope_mode`（默认 ALL）、`perm_version`（默认 1）、`indexed_perm_version`（默认 1）
  - 新建 `ai_knowledge_dept(knowledge_id, dept_id)`，唯一键 `uk_knowledge_dept`
  - 存量 4 库回填 `ALL/1/1`，已执行并核对：
    | id | 名称 | mode | perm | indexed |
    |---|---|---|---|---|
    | 3 | 流程系统库 | ALL | 1 | 1 |
    | 4 | 制度法规库 | ALL | 1 | 1 |
    | 5 | 合同商务库 | ALL | 1 | 1 |
    | 6 | 产品技术库 | ALL | 1 | 1 |
- `AiKnowledgeDO` 增加 `deptScopeMode/permVersion/indexedPermVersion` 字段。

## 未完成（阻断门禁）

1. **权限公式未落地**：未实现“角色绑定 + 部门交集 + 版本前置检查”的统一 `filter builder`；`/segment/search` 仍只按 knowledgeId 过滤。
2. **ES/Milvus 元数据未升级**：ES 仍写 `dept_scope=ALL` 常量；Milvus 仍只有 knowledgeId/documentId/segmentId；`dept_ids` 数组与 `permission_version` 未写入。
3. **fail-closed 未实现**：`perm_version != indexed_perm_version` 时整库跳过、无部门用户拒绝 CUSTOM 库、非法 dept id 拒绝等均未编码。
4. **ISSUE-102 未修复**：Milvus reindex 仍重复增实体；无确定性主键、无新集合+alias 切换、无自动重建/防风暴锁。
5. **同步版本号/tombstone 未实现**。
6. **权限双轨与探针矩阵未执行**：无变更服务方法（dept_scope 变更+版本递增+审计）、无放宽/撤权/解绑演练。
7. **ISSUE-103 未执行**：未做 88 题 × 4 路 × 32 次的 p50/p95/p99 补测。
8. **专项测试未补齐**：ES/Milvus 过滤、fail-closed、alias、重建幂等、同步乱序等测试均未新增。

## 停止原因（如实）

- 本批 8 项中第 1 项仅完成 DDL/DO；第 2 项要求 Milvus 数组/JSON 过滤能力实测并可能改用原生 SDK + alias，第 3–7 项互相依赖（alias→元数据→版本→探针→延迟），在当前会话内无法完成并验证。
- 按“任一项多轮尝试仍不过，停下上报障碍与证据，不许带账往下走”，停止，未进入阶段二。

## 风险与遗留

- 数据库已新增 3 列与 1 表（可重跑，默认值不影响旧逻辑）；Java 仅新增 DO 字段，未启用任何新过滤，旧行为不变。
- 三开关默认仍为 `mysql/simple/java`；红线文件未改。
- 下一步需先完成统一 filter builder 与 Milvus 原生过滤可行性验证（Milvus 3.0.0 JSON/ARRAY 字段 + alias），再继续 102/103。

## 证据

- SQL：`sql/mysql/upgrade/20261204_kb_permission.sql`
- 数据库回填查询结果（上文表）
- 未改代码路径：除 `AiKnowledgeDO` 三字段外无其他代码变更
---

## A. Milvus 3.0.0 能力实测（2026-12-04 21:06）

测试集合 `tuopu_cap_test`（pymilvus 2.5.4 直连 192.168.150.101:19530，测后已删除）：

| 能力 | 实测结果 | 证据 |
| --- | --- | --- |
| ARRAY 字段 | 支持 `ARRAY<INT64>`，空数组可插入、可过滤 | 3 行数据，dept_ids 含 `[]` |
| JSON 字段 | 支持 `JSON` 标量 | meta `{"k":"a"}` 可写入 |
| ARRAY 包含过滤 | `ARRAY_CONTAINS(dept_ids, 20004)` 精确命中 id=1；20005 命中 id=2；空数组不命中 | search 结果 `[1]/[2]` |
| 组合过滤（tenant+dept+perm） | `tenant == 1 and perm == 1 and ARRAY_CONTAINS(...)` 生效 | 仅 id=1 |
| topK 前过滤 | limit=10 时返回数等于过滤命中数（1/2/0），不是先取 10 再过滤 | 命中数随 expr 变化 |
| alias | `create_alias` / 通过 alias 连接读 / `alter_alias` / `drop_alias` 全部成功 | alias count=4，切换/删除无异常 |
| 确定性主键 upsert | 以 id=1 upsert 后查询 id=1 为新值（perm=2, dept=[20006]）；**num_entities 由 3 变 4（旧版本 tombstone 未即时压缩）** | query 结果 + num_entities |
| 缺失字段过滤 | `nonexist == 1` → `MilvusException code=1100 cannot parse expression ... field nonexist not exist`（**报错，不是全量返回**，满足 fail-closed） | 原始异常 |

### 路线判定

| 硬条件 | Spring AI MilvusVectorStore | 结论 |
| --- | --- | --- |
| alias 读写 | 不支持（固定 collectionName，无 alias 参数） | ✗ |
| ARRAY 包含过滤 | 不支持（仅 JSON metadata + 简单 eq） | ✗ |
| 组合过滤 topK 前 | 不可控（内部 build） | ✗ |
| 主键/upsert 可控 | 使用 UUID 主键，不可控 | ✗ |
| 缺失字段 fail-closed | 不可控 | ✗ |
| 与 ES 过滤语义一致 | 无法保证 | ✗ |

**判定：放弃 Spring AI MilvusVectorStore，改走原生 Milvus Java SDK**（tuopu_ 前缀集合 + alias 读）。该判定满足“缺一即改原生 SDK”的硬条件。

## B~D. 未开工

按串行顺序，A 完成后本应进入 B（权限公式服务方法 + filter builder + 双引擎元数据）。**本会话已接近上限，按软停规则留断点，未开始 B。**

## 断点（软停）

- **最后成功步骤**：A 完成，结论=原生 SDK；测试集合已清理，`tuopu_knowledge_segment` 保留（143 实体）。
- **失败命令/原始输出**：无（B 未开始）；A 的缺失字段异常原文见上表。
- **已改文件**：本报告追加；无代码改动（HEAD 仍 `ba9076c6`）。
- **未推送 commit**：无（仅本报告待提交）。
- **数据库状态**：`ai_knowledge` 已加 3 列，4 库 ALL/1/1；`ai_knowledge_dept` 空表；tenant100 无 KB 行。
- **集合状态**：Milvus `tuopu_knowledge_segment` 143；ES `tuopu_knowledge_segment` 143；`tuopu_cap_test` 已删。
- **下一步确切命令**：
  1. 在 `yudao-module-ai` 加 `io.milvus:milvus-sdk-java`，实现 `NativeMilvusRetrievalService`（schema：id INT64 主键=segmentId、tenant INT64、knowledge INT64、dept_ids ARRAY<INT64>、perm INT64、embedding FLOAT_VECTOR 1024、FLAT/COSINE）。
  2. 统一 `KnowledgeFilter` + `MilvusFilterTranslator`/`EsFilterTranslator`。
  3. 按 B→C→D 串行继续。
- **阻塞证据**：Spring AI MilvusVectorStore 不满足 alias/ARRAY/主键/缺失字段 4 项硬条件（上表）。
- **回滚方式**：删除 `ai_knowledge` 三列与 `ai_knowledge_dept`（SQL 反向）；代码回滚到 `ba9076c6`；Milvus 测试集合已删，无残留。

---

## 续批二 · 第 0 步 Java SDK 冒烟（2026-12-04 21:15）

- 依赖：`io.milvus:milvus-sdk-java:2.5.4`（本地 Maven 编译通过；服务端 Milvus 3.0.0）
- 测试类：`MilvusSdkSmokeTest`（只读现有 `tuopu_knowledge_segment`，不写数据、不 drop）
- 结果：**通过**（1 test, F0/E0）
  - connect 成功
  - `describeCollection` status=0
  - `getLoadState` = Loaded
  - `createAlias` / `alterAlias` / `dropAlias` 全部 status=0
- 未在 Java smoke 覆盖：ARRAY 字段建表、ARRAY_CONTAINS、STRONG search、upsert、delete、compact（这些目前只有 pymilvus 证据；按本续批要求，Java 侧需在 B 实现时补，不可直接平移）。

## 续批二断点（软停）

- **最后成功步骤**：第 0 步 Java SDK 冒烟通过。
- **失败命令/原始输出**：无（B 未开始）。
- **已改文件**：
  - `yudao-module-ai/pom.xml`（新增 milvus-sdk-java 2.5.4）
  - `MilvusSdkSmokeTest.java`（新增）
  - 本报告
- **未推送 commit**：无（本次将提交）。
- **数据库/集合状态**：`ai_knowledge` 三列 + `ai_knowledge_dept` 空表；4 库 ALL/1/1；Milvus `tuopu_knowledge_segment` 143、ES 143；无测试 alias 残留。
- **下一步确切命令**：
  1. 实现 `KnowledgeFilter` + `KnowledgePermissionService`（角色绑定/部门交集/版本前置/缓存纪律）+ 单元测试；
  2. 实现 `EsFilterTranslator` / `MilvusFilterTranslator`；ES 建新索引+alias 双写校验；Milvus 原生 schema（id=segmentId 主键、tenant/knowledge/dept_ids ARRAY/perm/embedding）。
  3. 按 C（alias 重建/逻辑对账/同步版本）→D（探针/延迟/专项测试）继续。
- **阻塞证据**：B–D 尚未实现，无法在本会话内完成并验证门禁；按软停规则停在此处。
- **回滚方式**：删除 `MilvusSdkSmokeTest` 与 pom 中 milvus-sdk-java 依赖；DB 回滚 SQL 见 20261204_kb_permission.sql 反操作；代码回退 `4555739e`。

---

## 任务 1 · Milvus 数据面补验（2026-12-04 21:22，通过）

测试类：`MilvusDataPlaneSmokeTest`，临时集合 `tuopu_cap_dp_<ts>`、alias `tuopu_cap_alias_<ts>`，finally 清理（dropAlias→release→drop）；清理后 `tuopu_cap*` 残留为空。

| 项 | 结果 |
| --- | --- |
| createCollection + ARRAY<INT64> | 通过；`FieldType.withDataType(DataType.Array).withElementType(DataType.Int64).withMaxCapacity(8)` |
| createIndex | 通过（FLAT/COSINE） |
| loadCollection 等 Loaded | 通过（轮询 getLoadState ≤30s） |
| insert 含空数组行 | 通过（`Collections.emptyList()` 作为 ARRAY 值） |
| query/search ARRAY_CONTAINS + tenant/perm 组合 | 通过；query/search 均只命中 id=1（tenant=1,perm=1,dept=20004） |
| STRONG 一致性 | Java 形态 `ConsistencyLevelEnum.STRONG`；insert/upsert/delete 后 STRONG 读可见性符合预期 |
| alias 读 | 通过：createAlias 后以 alias 做 STRONG query 命中 id=1（写未走 alias） |
| upsert 已有主键 | 通过：id=1 的 perm 由 1 更新为 2，STRONG query 恰 1 条 |
| delete 按主键 | 通过：delete id=2 后 STRONG query 0 条 |
| compact | `manualCompact` 返回 jobId；compact 后 STRONG query 仍可查（未做状态轮询到终态，属未覆盖细节） |

**重要发现（ISSUE-106）**：测试环境 Milvus gRPC 有 RateLimiter（`rate=0.1`），`flush` 连续调用被拒绝（`error code 8 rate limit exceeded`）；本次因 STRONG 读仍通过而测试未失败，但批量写入/重建必须做 flush 限速与退避，否则会部分失败。已记入问题清单。

## 任务 2–4 / C / D：未开始

- 任务 2 权限服务 + filter builder、任务 3 ES 元数据、任务 4 原生检索、C/D 均未实现。
- 本会话已接近上限，按软停规则停在此处；任务 1 已闭环（元数据面 + 数据面）。

## 断点（续批三）

- 最后成功：任务 1 数据面补验通过；临时集合已清理。
- 已改文件：`yudao-module-ai/pom.xml`（milvus-sdk-java 2.5.4）、`MilvusSdkSmokeTest`、`MilvusDataPlaneSmokeTest`、本报告。
- 未推送 commit：本次提交。
- DB/集合：`ai_knowledge` 三列 + `ai_knowledge_dept`；4 库 ALL/1/1；Milvus `tuopu_knowledge_segment` 143、ES 143；无测试集合/alias 残留。
- 下一步命令：按任务 2 实现 `KnowledgePermissionService`/`KnowledgeFilter`/translators + 单测，再任务 3 ES 新索引 alias、任务 4 原生 Milvus 服务。
- 阻塞证据：任务 1 通过，无技术阻塞；剩余为未实现工作量。
- 回滚：删除两个测试类与 SDK 依赖；DB 回滚见迁移脚本反操作；代码回退 `44e83cb1`。

---

## 任务 2 · 权限服务 + filter builder（部分完成，2026-12-04 21:40）

### 已完成
- `KnowledgePermissionService`：
  - 租户校验（`ai_knowledge.tenant_id` vs LoginUser.tenantId，跨租户拒绝并 ERROR）
  - 角色→库绑定（`ai_chat_role.knowledge_ids` 实时查库；`super_admin` 例外）
  - 部门范围：`ALL`/`CUSTOM`；CUSTOM 空集/非法/跨租户部门 fail-closed + ERROR
  - 无部门用户对 CUSTOM 拒绝；用户部门不在范围拒绝
  - `updateDeptScope`：仅服务方法、值变更才 `perm_version+1`、部门行更新同事务、AUDIT 日志；值未变不递增
  - 所有读取实时查库，无本地缓存
- `KnowledgeFilter` + `KnowledgeFilterBuilder`：schema 校验（mode/版本字段缺失直接配置错误）、版本不一致抛 `KnowledgeFilterVersionException`（整库跳过语义）、CUSTOM 空部门/无部门/不在范围分别异常。
- `EsFilterTranslator` / `MilvusFilterTranslator`：由统一条件翻译，输出 tenant/knowledge/permission_version + dept_ids terms / ARRAY_CONTAINS。
- 单元测试：`KnowledgeFilterBuilderTest` **9 tests F0/E0**（ALL、CUSTOM 交集、空部门、无部门、部门不符、版本不一致、字段缺失、租户为空、双翻译器结构断言）。

### 未完成（阻断任务 3/4）
- 权限服务尚未接入检索链路（`KeywordRetrievalService`/`VectorRetrievalService` 仍不调用 `checkAndBuild`）。
- `updateDeptScope` 的审计仅写应用日志，未落 `system_operate_log`。
- 任务 3（ES 新索引/alias/真实元数据）、任务 4（原生 Milvus 检索）、C/D 未开工。
- 因此 ISSUE-101 仍 OPEN，ISSUE-102/103 未动。

## 续批四断点（软停）

- 最后成功：任务 2 的权限服务/统一 builder/翻译器 + 9 条单测通过。
- 已改文件：`service/knowledge/permission/*`（6 个新类）、`KnowledgeFilterBuilderTest`、本报告。
- 未推送 commit：本次提交。
- DB/集合：`ai_knowledge` 三列 + `ai_knowledge_dept` 空表；4 库 ALL/1/1；Milvus/ES 各 143；无测试残留。
- 下一步命令：把 `KnowledgePermissionService.checkAndBuild` 接入双引擎检索入口；执行任务 3（ES v2 索引+alias）→任务 4（原生 Milvus）→C→D。
- 阻塞证据：任务 2 只完成服务与测试，尚未接入检索；任务 3/4 未开始。
- 回滚：删除 permission 包与测试；DB 回滚见迁移脚本反操作；代码回退 `ce26176f`。

---

## 任务 2 收尾（2026-12-04 21:55，部分完成）

### 已接入
- 检索入口接入清单：
  - `KeywordRetrievalService.retrieve`：入口强制 `KnowledgePermissionService.checkAndBuild`；无登录返回空；`KnowledgeFilterDeniedException`/`KnowledgeFilterVersionException` → 该库不可见（WARN 日志含租户/用户/库/原因，返回空）；其他异常不吞，向上抛出。
  - `VectorRetrievalService.retrieve`：同上。
  - 问答编排通过这两路继承；未发现其他直达 ES/Milvus/MySQL 段表的检索入口。
- super_admin 例外仅在 `KnowledgePermissionService.isSuperAdmin` 内按可信会话判定，仍受租户与版本检查。
- 审计落库：`updateDeptScope` 在同一 `@Transactional` 内 INSERT `system_operate_log`（type=AI_KB_PERM、sub_type=UPDATE_DEPT_SCOPE、biz_id=knowledgeId、action=mode 前后、extra=部门前后、creator=operator、tenant_id）；插入失败抛异常回滚变更。查询 SQL：
  `SELECT id,type,sub_type,biz_id,action,extra,creator,tenant_id FROM system_operate_log WHERE type='AI_KB_PERM' ORDER BY id DESC;`

### 测试
- `KeywordRetrievalServiceTest` 适配权限门禁（MockHttpServletRequest + LoginUser），2 tests 通过。
- `KnowledgeFilterBuilderTest` 9 tests 通过。
- AI 模块全量：**186 F0/E0/S85**（较 175 +9 权限 builder +1 SDK smoke +1 数据面 smoke）。

### 未完成 / 未验证
- **实活探针未执行**：CUSTOM 测试库、部门 A/B 检索对比、版本不一致整库跳过、updateDeptScope 真实变更与审计记录核对，均未做。原因：当前没有对外暴露的权限变更 API/页面，服务方法无法从窗口直接触发；需补一个受权限保护的管理入口或允许窗口用测试代码调用（待主审定）。
- 候选库服务端枚举（角色绑定 ∩ 请求范围）未在编排层实现；当前只做了单库入口校验。
- 基础设施异常的单库跳过/降级标记未实现（当前向上抛出，整个请求失败）。
- `system_operate_log` 审计尚无实际记录 id 证据。
- 任务 3（ES 新索引/alias）、任务 4（原生 Milvus）、C、D 未开工。

## 续批五断点（软停）

- 最后成功：权限门禁接入 Keyword/Vector、审计同事务写入、AI 186 F0/E0。
- 已改文件：`KnowledgePermissionService`（审计）、`KeywordRetrievalService`、`VectorRetrievalService`、`KeywordRetrievalServiceTest`、本报告。
- 未推送 commit：本次提交。
- DB/集合：`ai_knowledge` 三列 + `ai_knowledge_dept` 空表；4 库 ALL/1/1；ES/Milvus 各 143；无测试残留。
- 下一步命令：补受保护的管理入口/测试调用 → 实活探针 → 任务 3 → 4 → C → D。
- 阻塞证据：无变更入口，实活探针无法按“只经服务方法”执行；任务 3/4 未开始。
- 回滚：回退 commit；DB 回滚见迁移脚本反操作。

---

## 任务 2 关项尝试（2026-12-04 22:10，未关项）

### 已实现
- 新增 `RetrievalExceptionClassifier`：仅白名单基础设施异常（SocketTimeout/Connect/Timeout/IOException、Spring `DataAccessResourceFailure`、Redis `RedisConnectionFailure`、`io.milvus.exception`、ES `TransportException`）判定为 INFRA；其他异常与 Error 原样上抛。
- 新增 `RetrievalDegradationContext`（线程级不完整标记）。
- `KeywordRetrievalService` / `VectorRetrievalService` 外层包裹：
  - 权限拒绝/版本不一致 → 该库 EXCLUDED，返回空（不计故障）
  - 基础设施异常 → ERROR 日志 + 标记不完整 + 该库返回空
  - 编程错误 → 向上抛
- 回归：`KeywordRetrievalServiceTest` 2、`KnowledgeFilterBuilderTest` 9 通过；编译通过。

### 未达标（任务 2 不能关）
1. **不完整标记未对外可见**：`RetrievalDegradationContext` 只是线程变量，搜索接口/问答响应未携带该标记；“全部候选 INFRA_FAILED → 抛可观测错误”未实现（当前各库各自返回空，上层可能表现为空结果）。
2. 逐库超时与请求总 deadline 未实现。
3. 服务端候选库枚举（角色绑定 ∩ 请求范围）仍未实现；仅单库入口校验。
4. **实活探针未执行**（CUSTOM 测试库/部门 A/B/版本不一致/updateDeptScope 审计记录），原因同续批五：无变更入口，未授权测试代码调用。
5. `system_operate_log` 无实际探针记录 id。
6. 任务 3/4/C/D 未开工。

## 续批六断点（软停）

- 最后成功：基础设施异常分类与单库隔离代码、检索测试通过。
- 已改文件：`RetrievalExceptionClassifier`、`RetrievalDegradationContext`、Keyword/VectorRetrievalService、本报告。
- 未推送 commit：本次提交。
- DB/集合：同前（4 库 ALL/1/1；ES/Milvus 143）；无测试残留。
- 下一步命令：把降级标记接入搜索/问答响应；实现全候选 INFRA 抛错与逐库 deadline；补受保护测试调用跑实活探针；再做任务 3/4/C/D。
- 阻塞证据：不完整标记未贯通、无变更入口；任务 3/4 未开始。
- 回滚：回退本次 commit；DB 回滚见迁移脚本反操作。

---

## 续批七 · 尾单推进（2026-12-04 22:25）

### 尾单 3（部分完成）
- `AiKnowledgeSegmentSearchRespVO` 新增 additive 字段 `incomplete`（Boolean，默认 null/false 语义）；`/ai/knowledge/segment/search` 响应中每条结果携带。
- 检索控制器重置/读取 `RetrievalDegradationContext`：单库基础设施故障导致部分结果时 `incomplete=true`；权限/版本排除不置位。
- 全候选基础设施失败且结果为空：控制器抛 `IllegalStateException("知识库检索暂不可用：候选库均发生基础设施故障")`，不返回 `incomplete=false` 的假成功。
- 未完成：问答（chat）路径响应未携带 `incomplete`；未加 OpenAPI/契约测试；`incomplete` 无法区分“部分成功”与“全 infra 但有权限排除”的精确基数。

### 尾单 1/2/4/5 未完成
- 实活探针（CUSTOM 测试库/部门 A/B/版本不一致/updateDeptScope 审计）未执行：尚无 Spring 集成测试上下文/真实 DB 测试脚手架，测试代码调用服务方法需要新增集成测试基础设施。
- 偏差登记三条未写入 issues。
- 逐库超时/总 deadline/Future 取消/线程池隔离未实现。
- 故障注入测试未新增。

### 任务 3/4/C/D 未开工

## 续批七断点

- 最后成功：搜索接口 incomplete 字段与全 infra 抛错编译通过。
- 已改文件：`AiKnowledgeSegmentSearchRespVO`、`AiKnowledgeSegmentController`、本报告。
- 未推送 commit：本次提交。
- DB/集合：同前（4 库 ALL/1/1；ES/Milvus 143）。
- 下一步命令：补 chat 路径 incomplete；写 Spring 集成测试（真实 MySQL/ES/Milvus）跑探针；实现 deadline/线程池；再任务 3/4/C/D。
- 阻塞证据：任务 2 探针与超时未实现，任务 3/4 未开始。
- 回滚：回退本次 commit。

---

## 续批九 · 集成测试脚手架（交付并通过自验收，2026-12-04 22:50）

### 上下文形态
- 切片上下文不可用（`WebEnvironment.NONE` 启动时 Security `AuthenticationConfiguration` bean 缺失），改用**全量** `@SpringBootTest(classes=YudaoServerApplication.class, webEnvironment=RANDOM_PORT)` + `@ActiveProfiles({"local","integration"})`。
- 启动总耗时 **31.88s**（surefire 报告），fixture 建库/文档/分段/角色/部门范围 **719ms**。
- 真实 bean（测试打印）：
  - `permission=...KnowledgePermissionService$$SpringCGLIB$$0`
  - `keyword=...KeywordRetrievalService`
  - `vector=...VectorRetrievalService`
  - 未 mock 权限服务/检索服务。

### 连接目标
- MySQL：本地开发库 `ruoyi-vue-pro`（租户 1）
- ES：`http://192.168.150.101:9200`，版本断言 8.15.3
- Milvus：`192.168.150.101:19530`，`describeCollection(tuopu_knowledge_segment)` status=0
- Redis：本地 6379（local profile）

### 安全阀
- 测试类 `KnowledgeScaffoldIT`（`*IT`，surefire 默认不匹配）；常规回归不跑。
- `@Tag("integration")`、单线程（未开启并行）；所有 fixture 带 `runId=it<10位>`。
- 只写本次 knowledge/document/segment/role/user_role 行；既有 4 库只读。
- teardown 在 `@AfterAll` finally 语义内执行；断言 5 张表残留为 0；ES/Milvus 本次未写入（keyword=mysql/vector 未调用），无残留。

### 自验收结果
| 项 | 结果 |
| --- | --- |
| 上下文启动 | 成功（31.88s） |
| MySQL/ES/Milvus 健康 | 通过（SELECT 1 / ES 8.15.3 / Milvus describe status=0） |
| 两个部门用户 | 9506 zhangwei dept **20004**；9502 zhaopeng dept **20003** |
| 既有 ALL 库访问 | 测试角色绑定测试库后，两用户均通过权限服务校验（CUSTOM 前） |
| 权限链路 | 部门 A(20004) 用真实 `KeywordRetrievalService` 命中 fixture 片段；部门 B(20003) 返回空 |
| fixture 生命周期 | 建→读→删，5 表残留均 0（测试断言） |
| surefire | `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0`，报告 `yudao-server/target/surefire-reports/cn.iocoder.yudao.KnowledgeScaffoldIT.txt` |

### 执行命令
```
mvn -q -pl yudao-server -am -DskipTests install   # 首次/依赖变更
mvn -q -pl yudao-server -Dtest=KnowledgeScaffoldIT test
```

### 新增文件
- `yudao-server/src/test/java/cn/iocoder/yudao/KnowledgeScaffoldIT.java`
- `yudao-server/src/test/resources/application-integration.yaml`
- `yudao-server/pom.xml` 增加 `spring-boot-starter-test`（test scope）

### 边界
- 本脚手架证明真实 Spring 上下文 + 真实 MySQL/ES/Milvus + 权限服务/检索服务链路可用；不覆盖 chat 路径、超时/故障注入、任务 3/4/C/D。
- 下一单元按序：尾单 1 实活探针（复用本脚手架）→步 2→3→4→5→任务 3→4→C→D。

---

## 续批十 · 尾单 1 实活探针（通过，2026-12-04 23:20）

测试类：`KnowledgeProbeIT`（`*IT`，默认不跑；`@Tag("integration")`，RANDOM_PORT + local/integration）。
命令：`mvn -q -pl yudao-server -Dtest=KnowledgeProbeIT test`
surefire：`Tests run: 6, Failures: 0, Errors: 0, Skipped: 0`，报告 `yudao-server/target/surefire-reports/cn.iocoder.yudao.KnowledgeProbeIT.txt`。

### 场景与断言
| # | 场景 | 结果 |
| --- | --- | --- |
| 1 | 向量路部门 A(20004) 命中 fixture 片段 / 部门 B(20003) 返回空 | 通过（断言 segmentId） |
| 2 | 伪造库 id：真实未绑定 4、随机不存在 999999（keyword+vector） | 均返回空，无内容/总数泄露；顺带修复“不存在库 queryForObject 抛 EmptyResult”为显式拒绝 |
| 3 | updateDeptScope 空部门列表 | 抛异常，DB mode 保持 CUSTOM 原值 |
| 4 | 跨租户（上下文 tenant=2 调 tenant=1 库） | 抛 KnowledgeFilterDeniedException；DB 未变；审计计数不变 |
| 5 | perm_version ≠ indexed_perm_version | 两路均空；同时既有 ALL 库(id=3) 正常返回；刷回 indexed=perm 后 5s 内恢复可见 |
| 6 | 审计+效果：部门范围 A→B | system_operate_log id=**10593**，type=AI_KB_PERM、sub_type=UPDATE_DEPT_SCOPE、biz_id=14、action=mode:CUSTOM->CUSTOM、extra=depts:[20004]->[20003]、creator=probe-change、tenant_id=1；变更后 B 可见、A 不可见；随后恢复 A |

### 清理与残留
- fixture（knowledge/document/segment/role/user_role/ai_knowledge_dept）全部删除；DB 查询 `IT-PROBE-KB-%`、`IT-PROBE-ROLE-%` 均为 0。
- 审计行 10593 按约定保留，不纳入残留判据。
- 向量 store 中 fixture 文档已 delete。

### 默认不跑证据
- 类名 `*IT`，不在 surefire 默认 include（`*Test`/`Test*`/`*Tests`/`*TestCase`）。
- 执行 `mvn -q -pl yudao-server test`（无 `-Dtest`）exit=0，日志无 `Knowledge*IT` 运行记录；两个 IT 的 surefire txt 为历史文件。

### 证据边界
管理入口（API/页面）未建（ISSUE-108），本探针只证明服务方法、检索接入、审计落库的行为，不证明管理入口鉴权与可达性。

### 代码修正（探针暴露）
- `KnowledgePermissionService.checkAndBuild`：不存在的库由 `queryForObject` 异常改为列表判空后显式拒绝（fail-closed）。
- `updateDeptScope`：新增租户上下文与传入 tenantId 一致性校验（跨租户拒绝）。

---

## 续批十一 · 前置两修复 + 步 2（部分完成，2026-12-04 23:45）

### 前置 1：语义区分
- `KnowledgeFilterDeniedException` 新增 `reasonCode`：
  - `KB_NOT_FOUND`（库不存在）、`TENANT_MISMATCH`（跨租户）、`ROLE_UNBOUND`（角色未绑定）、`NO_DEPT`、`DEPT_NOT_IN_SCOPE`。
- `checkAndBuild`：库不存在与租户不匹配已分流；角色未绑定用 ROLE_UNBOUND；builder 的无部门/部门不符带码。
- 单测 `KnowledgeFilterBuilderTest` 9 tests 通过（NO_DEPT / DEPT_NOT_IN_SCOPE 已断言 reasonCode）。
- 多结果/DB 异常：不存在库已从 `queryForObject` 异常改为列表判空拒绝；DB 异常未被吞为空（向外抛）。

### 前置 2：入口覆盖
| 公开入口 | 租户守卫 | 结论 |
| --- | --- | --- |
| `checkAndBuild(knowledge, loginUser)` | 查 `ai_knowledge.tenant_id` 与 LoginUser.tenantId 比对 | 覆盖 |
| `updateDeptScope(knowledgeId, tenantId, ...)` | 新增 TenantContextHolder 与传入 tenantId 一致性校验 | 覆盖 |
| `loadDeptScope(knowledgeId, tenantId)` | SQL 自带 tenant_id，部门再校验 system_dept 同租户 | 覆盖 |
| `isRoleBound(user, knowledgeId)` | 仅角色绑定，无库数据返回；不单独取库 | 不涉及租户数据 |
- 跨租户负向：`KnowledgeProbeIT.crossTenantRejected` 断言拒绝、DB 未变、审计计数不变。

### 步 2（部分）
- `AiChatMessageSendRespVO` 新增 `incomplete`；`AiChatMessageServiceImpl` 在知识召回前 reset，响应（同步与流式 final 对象）set 该标记。
- 全 INFRA 错误码：新增 `104000004`？实际 `1_040_004_004 KB_INFRA_UNAVAILABLE`（“知识库检索暂不可用：候选库均发生基础设施故障”），搜索控制器由 `IllegalStateException` 改为抛该业务异常，对外稳定业务码。
- 未完成：OpenAPI/schema 三态登记、契约测试、非法配置、chat 路径的三态故障注入验证；IllegalStateException 技术债登记未写 issues。
- 全 INFRA 的 HTTP 状态仍为项目统一 HTTP 200 + 业务码（未改成 503），需主审确认是否接受。

### 回归
- AI 模块全量：**186 F0/E0/S85**。
- `KnowledgeProbeIT`：**6 F0/E0/S0**（真实 MySQL/ES/Milvus/Redis，含权限 A/B、伪造库、跨租户、版本恢复、审计 id 10593 场景）。

### 未完成
- 步 3 双层超时/线程池、步 4 故障注入、步 5 回归关项（任务 2 未关）。
- 任务 3/4/C/D 未开工。

---

## 续批十一（补）· 脚手架清理口子 + 前置两修复定向回归（2026-12-04 23:55）

### 1. 脚手架清理口子（KnowledgeScaffoldIT）
- `tearDown` 去掉 `started` 门：改为按 `roleId/segmentId/documentId/knowledgeId` 逐项判非空再删（`system_user_role` 随 roleId 一并删两行），setUp 任一步失败都能清掉已插部分。
- 残留断言同步改为逐项判空执行，便于定位是哪张表没清干净。
- 类注释补**手动清理 SQL**（`IT-KB-%` / `IT-ROLE-%` + runId 前缀，覆盖 `ai_knowledge`、`ai_knowledge_document`、`ai_knowledge_segment`、`ai_chat_role`、`ai_knowledge_dept`、`system_user_role`），防进程被杀时 tearDown 未执行。
- setUp 补 `TenantContextHolder.setTenantId(1L)`（`updateDeptScope` 租户守卫要求），tearDown 末尾 `clear()`。

**意外收获（新逻辑当场被验证）**：首次重跑时 setUp 在 `updateDeptScope` 抛“跨租户变更被拒绝”而失败，tearDown 仍执行并清空全部 fixture；DB 复核 kb/doc/role/seg/user_role **残留均 0**。补上下文后重跑通过。

### 2. 重跑结果
| 项 | 命令 | 结果 |
| --- | --- | --- |
| 脚手架自验收 | `mvn -o -pl yudao-server -Dtest=KnowledgeScaffoldIT test` | **1 test，F0/E0/S0**，26.03s，knowledgeId=17 |
| 残留复核 | SQL 统计 `IT-KB-%`/`IT-DOC-%`/`IT-ROLE-%`/`集成测试标记 %` | kb=0 doc=0 role=0 seg=0 user_role=0 |
| 实活探针（回归） | `mvn -o -pl yudao-server -Dtest=KnowledgeProbeIT test` | **6 tests，F0/E0/S0**，29.26s，审计 id **10600** |
| 权限定向单测 | `mvn -o -pl yudao-module-ai -Dtest=KnowledgePermissionServiceTest,KnowledgeFilterBuilderTest test` | **30 tests，F0/E0**（21+9） |

### 3. 环境修复（非代码）
- 开工时 ES/Milvus/SSH 全部“TCP 可连但立即 EOF”，`192.168.150.2` NAT 网关不可达、ARP Incomplete → 判定 **VM 未开机**，非代码问题。
- 本机 FlClash TUN 占 `0.0.0.0/0`，曾把 VM 流量劫持到假 IP；`192.168.150.0/24` 已有 VMnet8 直连路由（metric 256），VM 开机后自动恢复。
- 处理：`vmrun start /e/VMimages/centos.vmx nogui` 启动 VM；ES 8.15.3 恢复 200，Milvus 19530、Redis 6379（本机 `E:/xm/redis` 重启）均就绪。

### 4. 前置两修复定向回归（新增断言）
- `KnowledgePermissionServiceTest`（21 tests）覆盖：
  - 三类否定码互不相同且分支不同：`KB_NOT_FOUND`（不查角色绑定）/`TENANT_MISMATCH`/`ROLE_UNBOUND`，另加 `NO_DEPT`/`DEPT_NOT_IN_SCOPE`；
  - **多结果 fail-closed**：`ai_knowledge` 主键查出 2 行 → `KnowledgeFilterConfigException`，即使首行恰为本租户也不放行；
  - **DB 异常不被吞**：`CannotGetJdbcConnectionException`/`QueryTimeoutException` 原样上抛，不转成“库不可见”；
  - `updateDeptScope`：跨租户/无上下文 → 零查库零写入；库不在本租户 → `NOT_FOUND`；审计写失败 → 异常上抛；值未变 → 不递增版本不写审计；UPDATE/DELETE/INSERT 均带 `tenant_id`，`UPDATE` 影响行数 ≠ 1 即拒绝；happy path 审计为最后一笔写入。
- 生产代码配套：
  - 新增 `AuthorizedKnowledge(knowledge, filter)` 凭证类型（只能由 `authorize()` 签发），供检索层在线程池中免重复查库；
  - `checkAndBuild` 多行记录显式拒绝；`NOT_FOUND` 降为 `warn`（原为 `error`，避免伪造库刷错误日志），`TENANT_MISMATCH` 保持 `error`；
  - `updateDeptScope` 的库存在性检查由 `queryForMap` 改为 `queryForList` + 行数判定，`UPDATE` 影响行数校验；
  - `isRoleBound`/`isSuperAdmin`/`loadDeptScope`/`userDeptId` 收为 private，公开入口收敛为 `authorize`、`checkAndBuild`、`updateDeptScope`。

---

## 续批十一 · 步 2 收尾（三态 + 错误映射矩阵 + OpenAPI 锁定 + 契约测试，2026-12-05 00:35）

### 1. 三态模型（钉死）
`KnowledgeRetrievalState`：**ALLOW / DENY(reason_code) / ERROR(infra_code)**，判定在服务层 `RetrievalOutcome.assertServicable()` 一处收口：

| 局面 | 裁决 | incomplete |
| --- | --- | --- |
| 无 infra 失败，有结果 | ALLOW | false |
| 无 infra 失败，无结果（engine 成功但空 / 全为排除项） | DENY | false |
| 有 infra 失败，至少一路成功且有结果 | ALLOW | **true** |
| 有 infra 失败，尝试过的路全失败 | ERROR | 不返回结果 |
| 有 infra 失败，部分成功但**无任何结果** | ERROR | 不返回结果（无法证明“确实无匹配”，不伪装空结果） |

- 排除项（权限/版本）在授权阶段短路，**零引擎调用**，永不计入失败与超时。
- 基础设施错误不降级成业务拒绝；未知异常原样上抛走框架稳定 INTERNAL（500），**不落任何否定码、不默认 ACCESS_DENIED**。

### 2. 短路顺序（已落代码）
- 读路径：无登录上下文（`NO_LOGIN_CONTEXT`，零查库）→ 无租户上下文（`NO_TENANT_CONTEXT`，零查库）→ KB 存在性（查询**自带 `tenant_id`**，命中即短路不查绑定）→ 角色绑定 → 部门范围（`PERM_VERSION_MISMATCH` / `NO_DEPT` / `DEPT_NOT_IN_SCOPE`）。
- 写路径：无租户上下文（零查库）→ 入口租户错配（零查库）→ 入参/配置 → KB 存在性（带 `tenant_id`）→ 部门合法性 → 值未变即止（零写入）→ 写入；`UPDATE` 影响行数 ≠ 1 或审计失败整笔回滚。
- 语义变化（有意）：读路径存在性查询带 `tenant_id` 后，**跨租户读与不存在库同为 `KB_NOT_FOUND`**（不泄露存在性）；`TENANT_MISMATCH` 只用于写入口错配。

### 3. 码表分命名空间（不跨类复用、已定码不改名不改号）
| 命名空间 | 码 | 说明 |
| --- | --- | --- |
| DENY | `NO_LOGIN_CONTEXT` `NO_TENANT_CONTEXT` `KB_NOT_FOUND` `TENANT_MISMATCH` `ROLE_UNBOUND` `PERM_VERSION_MISMATCH` `NO_DEPT` `DEPT_NOT_IN_SCOPE` | 业务否定，HTTP 200 空数组（外溢兜底 403 通用码） |
| INVARIANT | `DATA_INCONSISTENT` `CONFIG_INVALID` | 多结果、UPDATE 行数≠1、mode=CUSTOM 却无部门行、部门行悬空、perm_version 缺失 → HTTP 500 + `1040004011`/`1040004012` |
| INFRA | `KB_INFRA_UNAVAILABLE`(1040004004，保留原号) `KB_RETRIEVAL_TIMEOUT`(005) `KB_ENGINE_RATE_LIMITED`(006) `KB_ENGINE_AUTH_FAILED`(007) `KB_ENGINE_EMPTY_RESPONSE`(008) `KB_ENGINE_BAD_RESPONSE`(009) `KB_RETRIEVAL_OVERLOADED`(010) | HTTP 503 |

- 多结果拒绝**与行序无关**：逐行校验租户，首行他租户同样拒（有断言）。
- `KnowledgeFilterVersionException` 现继承否定异常，带 `PERM_VERSION_MISMATCH`，不再算 infra。
- 新增 `AuthorizedKnowledge` 凭证（只能由 `authorize()` 签发），检索层线程池内不再重复查库。

### 4. 分类器（只按类型/状态，不按 message）
`RetrievalExceptionClassifier` 自外向内遍历 cause 链，**首个可判定者**决定类别：
- 超时：`InterruptedIOException`/`HttpTimeoutException`/`TimeoutException`/`QueryTimeoutException`/`SQLTimeoutException` ∪ HTTP 408/504 ∪ gRPC `DEADLINE_EXCEEDED` ∪ 预算耗尽
- 限流：HTTP 429 ∪ gRPC `RESOURCE_EXHAUSTED` ∪ Milvus `RateLimit(49)`
- 下游鉴权失败（**infra**，非调用方无权限）：HTTP 401/403 ∪ gRPC `UNAUTHENTICATED`/`PERMISSION_DENIED` ∪ Milvus `PermissionDenied(3)`
- 空响应：HTTP 2xx 缺结果节点 / 引擎返回 null（结果节点存在但为空数组 = 正常空，不在此列）
- 格式错：JSON 解析失败 ∪ 其它 4xx ∪ 请求类 gRPC 码 ∪ Milvus `Illegal*` ∪ 结果缺合法 segmentId
- 不可用：连接/IO/资源失败 ∪ HTTP 5xx（504 归超时）∪ 其它 gRPC 码
- 过载：本服务检索线程池拒绝
- 无法判定 → `null` → 上抛 INTERNAL。**纠正事实**：SDK 枚举 `RateLimit = 49`、`IllegalCollectionName = 9`，ISSUE-106 的“code 8”是服务端 merr 文本码，不冲突。

### 5. 契约与文档（三件齐）
| 件 | 载体 | 验证 |
| --- | --- | --- |
| 矩阵文档 | `out/overnight-work/kb-error-mapping-matrix.md`（**由枚举元数据生成，禁止手改**） | `RetrievalErrorMatrixTest`：行数=码表行数、每行 8 字段齐全、命名空间不重复、已定码锁定、落盘内容与渲染一致 |
| OpenAPI 枚举 | `KnowledgeRetrievalErrorRespVO`（code/state/retryable allowableValues）+ 搜索端点 `@ApiResponses` 200/403/500/503 | `KnowledgeRetrievalOpenApiContractTest`：枚举集合与码表**完全相等**、state 锁定 DENY/ERROR、四状态齐全 |
| 契约测试 | `KnowledgeRetrievalStateContractTest`(10)、`RetrievalExceptionClassifierTest`(11)、`KnowledgeRetrievalExceptionHandlerTest`(4) | 返回码 + HTTP 状态码 + 零副作用断言（排除项不计尝试、处理器无 DB/Mapper 字段、消息不含租户/上游地址） |

### 6. 其它落地
- ES 查询不再静默吞异常：`ElasticsearchIndexService.search` 失败上抛、缺 `hits.hits` 节点抛 `ENGINE_EMPTY_RESPONSE`、客户端未就绪抛 `INFRA_UNAVAILABLE`（原实现返回空列表 = 把 infra 伪装成“无命中”）。
- 向量路：引擎返回 `null` → `ENGINE_EMPTY_RESPONSE`；有返回但无合法 `segmentId` → `ENGINE_BAD_RESPONSE`。
- chat：新增 `searchKnowledgeSegments` 多库入口（逐库授权 + 三态裁决）；同步/流式都不再裸答——全候选 infra 失败直接抛稳定码。
- **修掉流式 `incomplete` 丢失**：原实现于 `Flux.map` 的 NIO 线程读 ThreadLocal；现改为请求线程捕获局部变量。
- 删除 `RetrievalDegradationContext`（ThreadLocal 三态彻底移除）。
- ISSUE-110 登记：Spring AI Milvus 封装丢服务端错误类型，Milvus 限流/鉴权暂只能归 `INFRA_UNAVAILABLE`，任务 4 原生读路径细分子。

### 7. 回归计数
| 命令 | 结果 |
| --- | --- |
| `mvn -o -pl yudao-module-ai test` | **243 tests，F0/E0/S85**（上批 186 → 新增 57） |
| `mvn -o -pl yudao-server -Dtest=KnowledgeProbeIT test` | **6 tests，F0/E0/S0**，审计 id 10603 |

### 8. 未完成（步 3 起）
- 步 3 双层超时 / 有界线程池；步 4 故障注入套件（矩阵每类的注入用例）；步 5 关任务 2。
- 任务 3/4/C/D。

---

## 续批十一 · 步 2 收口补充（三项，2026-12-05 00:55）

### 1. 「部分失败无结果 → ERROR」的调用方契约
- 错误响应新增 `partialFailure`：`failedSources`（失败源数）、`emptySucceededSources`（成功但为空的源数）、`cause`（原因维度）、`retryable`。
- 响应头 `Cache-Control: no-store` + `Pragma: no-cache` → **不许缓存**；文档与 OpenAPI 明示**不许把 ERROR 转成空列表**（空列表只表示 DENY）。
- `RetrievalOutcome` 新增 `emptySucceeded` 计数与 `causes` 分布；`KnowledgeRetrievalUnavailableException` 携带 partial_failure 明细。
- 契约测试两条（锁定）：
  - **1 故障 + 1 真空 → ERROR**：断言 `failedSources=1`、`emptySucceededSources=1`、`cause=RATE_LIMITED`、`retryable=true`；
  - **1 故障 + 1 命中 → ALLOW + incomplete=true**：不抛错、`failedSources=1`、`emptySucceededSources=0`。
- 另有 2 条：UNKNOWN 原因 `retryable=false`、处理器返回 `no-store` + `partial_failure` 结构。

### 2. 读路径 KB_NOT_FOUND：外统一、内细分
- 对外码与 OpenAPI 枚举**不变**（仍只有 `KB_NOT_FOUND`，未新增码）。
- 内部新增 `KnowledgeDenyInternalReason`：`TRUE_NOT_FOUND` / `TENANT_SCOPE_MISS`（另有 login/tenant/entry-mismatch/role/version/dept 细分）。
- 实现：否定路径追加一次**不带 tenant_id** 的存在性查询做分类（放行路径零额外开销）；命中他租户行 → `TENANT_SCOPE_MISS`。
- 审计：独立 logger `KB_SECURITY_AUDIT` 结构化输出 `event/code/internal_reason/level/user/tenant/knowledge`。走日志而非 DB 行，是因为否定路径副作用预算为零写入，落库会被伪造 id 的探测打爆。
- 指标：`kb_permission_denied_total{code,internal_reason}` 之外，**`kb_permission_tenant_scope_miss_total` 与 `kb_permission_not_found_total` 分开计数**，前者可独立告警。
- 测试：`KnowledgeSecurityMetricsTest` 5 条（专用计数器互不污染、无 registry 不抛错等）；权限单测断言“授权查询带 tenant_id、分类查询才可不带”。

### 3. ISSUE-110 cause=UNKNOWN 口径
- 新增 `InfraCause`（10 类）；`Classification(code, cause)`；分类器按类型/状态给出原因。
- 封装丢类型的 `INFRA_UNAVAILABLE` → `cause=UNKNOWN`、`retryable=false`（**不承诺自动重试**，至多有限退避），指标单列 `kb_retrieval_unknown_cause_total`。
- ISSUE-110 已回填该口径，任务 4 原生 `R.getStatus()` 细分后删除。

### 4. 矩阵文档同步（由枚举生成）
新增章节：ERROR 调用方契约（partial_failure/no-store/不许转空列表/两条锁定用例）、KB_NOT_FOUND 外统一内细分表、UNKNOWN 口径。矩阵仍由 `RetrievalErrorMatrix.render()` 生成，测试锁字段齐全。

### 5. 回归
- `mvn -o -pl yudao-module-ai test`：**252 tests，F0/E0/S85**（步 2 收尾前 243 → +9）。
- VM 保持开启（ES/Milvus 供步 3/4 与任务 3/4/C/D 全程使用）。

---

## 续批十一 · 步 3（日志审计纪律 + 双层超时 + 有界线程池，2026-12-05 01:10）

### 1. 日志审计代码内最低要求
- **级别分工**：`TENANT_SCOPE_MISS`（越权探测）→ **WARN**；`TRUE_NOT_FOUND` 及其它否定 → **INFO**。
- **独立 logger**：`KB_SECURITY_AUDIT`；新增 `SecurityAuditLoggerGuard` 启动即校验，若被全局降噪（有效级别 > INFO）或被置 `additivity=false`，强制恢复并告警——**不许被降噪/采样关掉**。
- **必含字段**（顺序固定）：`event=KB_PERMISSION_DENY decision=DENY request_id trace_id tenant_id actor target_kb_id internal_reason external_code query_phase`。
- **不记 payload**：无 KB 内容、无 token、无 query 文本；`target_kb_id`/`tenant_id` 规范化（只接受正整数，否则 `-`），`actor` 空则 `anonymous`。
- **防注入**：所有字符串字段过 `safe()`——控制/格式字符替换为 `_`、限长 128，单条事件不会裂成多行。
- **不做采样**：每条否定恰好一行（测试断言 2 次否定 = 2 条日志）；预留 `recordAuditDropped`，若将来接入限流，丢弃必须计入 `kb_permission_audit_dropped_total`，当前恒为 0。
- **指标全量**：双计数器即全量口径（`kb_permission_denied_total{code,internal_reason}` + 两个专用计数器）。

### 2. 分类查询纪律
- 只做 `SELECT 1 FROM ai_knowledge WHERE id = ? AND deleted = 0 LIMIT 1`（主键等值 + limit 1），输入先规范化（`id<=0/null` 直接判真不存在）。
- 不参与授权判定、不写缓存；**自身失败不改变对外码**：仍抛 `KB_NOT_FOUND`，内部记 `CLASSIFICATION_FAILED` 并 WARN，指标归入总量。
- 写路径同口径（`updateDeptScope` 的 KB_NOT_FOUND 分支也做分类，`query_phase=WRITE`）。

### 3. 双层超时
| 层 | 位置 | 数值（默认） | 依据 |
| --- | --- | --- | --- |
| 内层 连接 | ES `RestClient` / DashScope embedding `RestClient` | 500ms | 建连通常 <100ms，留 5 倍余量 |
| 内层 读取 | 同上 + Milvus `rpcDeadlineMs` | 1200ms | 必须 < 单库预算 1500ms（否则外层先到、内层永不生效） |
| 外层 单路预算 | `min(perKnowledgeMs, 剩余总 deadline)` | 1500ms | 单库双路 p95 400–700ms（阶段一实测），2 倍余量 |
| 外层 总 deadline | `totalMs` | 4000ms | 最多 4 库 × 2 路，保证最坏 2 路超时后仍有结果可 incomplete 返回 |

- 全程单调时钟 `System.nanoTime()`；`Future.get(budgetNanos, NANOSECONDS)`。
- 超时 → `future.cancel(true)`；调用线程被中断 → **恢复中断位**再收尾（测试断言）。
- **未启动的路不再调用**：采用“预填 poolSize + 取一个补一个”的惰性提交，deadline 后不再 submit，剩余路显式记 `RETRIEVAL_TIMEOUT`（不静默丢）。
- 在飞结果忽略：取消后不读取；取消导致的中断异常统一按超时记账。
- **排除项永不计超时**：授权在请求线程完成，排除的库根本不生成任务。

### 4. 有界线程池
- 独立 `ThreadPoolExecutor` bean `knowledgeRetrievalExecutor`：core=max=poolSize(8)、有界队列 64、线程名 `kb-retrieval-N`、daemon、`allowCoreThreadTimeOut(true)`（空闲回收）。
- **拒绝策略 AbortPolicy**：池满立即 `RejectedExecutionException` → 记 `OVERLOADED`（retryable），不排队、不回退到请求线程（避免不可控长尾）。
- 生命周期：`KnowledgeRetrievalExecutorLifecycle`（SmartLifecycle）在停机时 `shutdownNow` + 5s 等待终止。
- **租户上下文**：工作线程不携带登录态，任务体用 `TenantUtils.execute(tenantId, …)` 显式切租户并自动恢复，避免线程复用串租户。

### 5. 修掉一个真实缺陷（并发暴露）
`cancel(true)` 后工作线程会带着**陈旧中断位**复活，池复用时下一个任务一进来就被打断（真实引擎的 sleep/IO 会立即抛 `InterruptedException`）。已在任务入口 `Thread.interrupted()` 清理——取消只针对被取消的那个任务，中断位不得跨任务传播。

### 6. 数值配置化与非法值处理
- 配置前缀 `yudao.ai.retrieval.budget`：`per-knowledge-ms`、`total-ms`、`inner-connect-timeout-ms`、`inner-read-timeout-ms`、`pool-size`、`queue-capacity`、`keep-alive-seconds`。
- **非法值处理选“钳制”**：≤0 恢复默认；总预算 < 单库预算则抬高；内层读超时 ≥ 单库预算则压到 `单库预算-100`（至少 1ms）；队列 <0 恢复 64。钳制触发时 WARN 打印原值→新值，未触发则 INFO 打印最终值。理由：运维误配不应让整个 AI 模块起不来。

### 7. 验证
| 命令 | 结果 |
| --- | --- |
| `mvn -o -pl yudao-module-ai test` | **274 tests，F0/E0/S85**（步 3 前 252 → +22） |
| `mvn -o -pl yudao-server -Dtest='KnowledgeProbeIT,KnowledgeScaffoldIT' test` | **7 tests，F0/E0/S0**（探针 6 + 脚手架 1，审计 id 10606） |

步 3 专项测试：`RetrievalBudgetPropertiesTest`(6)、`KnowledgeRecallOrchestratorBudgetTest`(6，含取消/中断恢复/池满/无线程泄漏)、`SecurityAuditLoggingTest`(8，含注入清洗与级别分工)、权限分类纪律 2 条。

---

## 续批十一 · 步 4 前置 P0 补丁（独立提交，2026-12-05 01:35）

### P0-1 安全字段取库中现值
- `checkAndBuild` 的存在性查询扩为
  `SELECT tenant_id, dept_scope_mode, perm_version, indexed_perm_version FROM ai_knowledge WHERE id=? AND tenant_id=? AND deleted=0`。
- 用现读值覆盖 DO 的安全字段后交 `filterBuilder.build`，**不再信任调用方 DO 的 dept_scope_mode/perm_version/indexed_perm_version**（DO 可能来自缓存、旧快照或被构造的请求参数）；embedding 模型/topK/阈值仍沿用调用方。
- 多行仍 fail-closed：逐行校验租户（与行序无关）后按 `DATA_INCONSISTENT` 拒绝。
- 定向测试：库中 `perm=2/indexed=1` + 传入 DO `1/1` → `PERM_VERSION_MISMATCH` 整库拒绝；库中 `CUSTOM` + DO 声称 `ALL` → 仍按 CUSTOM 判定；库中 `1/1` + DO `2/1` → 放行且 filter 版本取库中值。

### P0-2 写路径乐观锁
- 读改前 `perm_version`；UPDATE 改为 `... WHERE id=? AND tenant_id=? AND perm_version=?`（改前值）。
- 影响 0 行 → 新增不变量码 `CONCURRENT_MODIFICATION` 拒绝（对外仍映射 `KB_DATA_INCONSISTENT`/500），**不覆盖他人修改、不写审计**；UPDATE 与 DELETE+INSERT 部门行、审计写入仍在同一 `@Transactional`。
- 定向测试：`UPDATE` 返回 0 → 拒绝、`UPDATE` 语句含 `AND perm_version = ?`、无 `system_operate_log` 写入；happy path 审计为最后一笔。

### P0-3 注释与实现对齐
- `classifyNotFound` 注释改为与 exists 实现一致：`SELECT 1 ... WHERE id=? AND deleted=0 LIMIT 1`（主键等值、最多一行，**没有多行分支**）；`id<=0/null` 直接判真不存在不发查询；查到行=他租户存在（越权探测），查不到=真不存在；不参与授权、不写缓存、自身异常不改对外码。

### P0-4 账本类型化，禁止文本解析
- `RetrievalOutcome` 新增 `Map<FailureKey(code,cause), Integer> failureKeys` 与 `record FailureKey`；`dominantCause()` 改查类型化 Map。
- **全文已无 `contains("code=")` / `contains("cause=")`**（grep 为 0；`failureNotes` 仅供人工排障）。
- `retryable()` 改为**按全量失败计数聚合、固定优先级“不可重试优先”**：任一失败键的码或原因不可重试即整体不可重试，不再由 dominantCause 推导。
- 定向测试：detail 内含 `code=ENGINE_AUTH_FAILED cause=UNKNOWN` 等伪造子串时，dominant 码/原因仍取真实类型；`TIMEOUT×2 + BAD_RESPONSE×1` → 整体不可重试；全可重试（超时+限流）→ 可重试。

### 完成凭据
| 项 | 命令 | 结果 |
| --- | --- | --- |
| P0 定向 | `mvn -o -pl yudao-module-ai -Dtest='KnowledgePermissionServiceTest,KnowledgeRetrievalStateContractTest,RetrievalErrorMatrixTest' test` | **42 tests，F0/E0**（22+15+5） |
| AI 全量 | `mvn -o -pl yudao-module-ai test` | **275 tests，F0/E0/S85** |
| 矩阵再生成 | 由 `RetrievalErrorMatrixTest` 落盘 | 已含 `CONCURRENT_MODIFICATION` 行 |
| 文本解析残留 | `grep -rn 'contains("code=")\|contains("cause=")'` | **0 命中** |

---

## 续批十一 · 步 4 开篇尾项（CONCURRENT_MODIFICATION 交界 + 逐字段权威 + 真实并发，2026-12-05 02:05）

### 1. CONCURRENT_MODIFICATION × 失败聚合
- 失败键升级为**类型化 sealed** `FailureKey`：`InfraKey(RetrievalInfraCode, InfraCause)` 与 `InvariantKey(KnowledgeInvariantCode)` 同表计数、码值互不复用。
- 新增 `recordInvariantFailure(...)`：不变量进 `failureKeyCounts()`，并置 `blockingInvariants`。
- **钉死语义**：不变量一律 `retryable=false`、fail-closed、由上层**显式重读**后再决定是否重试；`assertServicable(hasResults)` 见不变量即抛（即使已有结果）。
- 混合断言：`RETRIEVAL_TIMEOUT`（可重试）+ `CONCURRENT_MODIFICATION` → **整体不可重试**；`failureKeyCounts()` 含 `InvariantKey`；`assertServicable(true)` 仍抛不变量。
- orchestrator 在授权阶段捕获 `KnowledgeFilterInvariantException` → 记账后立即上抛（fail-closed）。
- **内部码不外泄**：处理器日志不再打印不变量码；异常消息为中文说明（不含枚举名）；断言响应体、处理器日志、异常 `toString()` 均不含 `CONCURRENT_MODIFICATION`。
- `UPDATE` 影响行数 **>1** 同样 fail-closed（与 0 行同码，日志区分“并发或重复”）。

### 2. 快照权威覆盖逐字段断言
| 字段 | 用例 | 断言 |
| --- | --- | --- |
| `tenant_id` | 查询返回他租户行（带 tenant_id 查询不应返回） | `DATA_INCONSISTENT` fail-closed |
| `dept_scope_mode` | 库 CUSTOM、DO 声称 ALL | 仍按 CUSTOM 判定，部门不符即 `DEPT_NOT_IN_SCOPE` |
| `perm_version` | 库 2/1、DO 1/1 | `PERM_VERSION_MISMATCH` 整库拒绝 |
| `indexed_perm_version` | 库 1/2、DO 1/1 | 仍 `PERM_VERSION_MISMATCH`（反向不一致同样拒） |
| 反向对照 | 库 1/1、DO 2/1 | 放行，filter 版本取库中 1 |

### 3. 真实 DB 并发用例（`KnowledgeScaffoldIT.concurrentDeptScopeUpdate`）
- 手法：主线程用独立连接 `SELECT ... FOR UPDATE` 持行锁，并在**未提交**状态推进 `perm_version`（其它事务普通 SELECT 仍见旧值），服务线程读旧版本后卡在 UPDATE；释放锁提交 → 条件失效 → 0 行。
- 断言：失败方 `CONCURRENT_MODIFICATION`；版本只被 blocker 推进一次；**审计零新增**；部门行未被改写（整体回滚）。
- 再走“显式重读后重试”路径 → 成功且恰好一条审计、部门行为新值；最后恢复现场。
- 顺带修正：`setUp` 在 `updateDeptScope` 后同步 `indexed_perm_version`（安全字段改取库中值后必须对齐，否则整库版本未就绪）。
- 稳定性：连跑 3 次通过。

### 4. 完成凭据
| 项 | 命令 | 结果 |
| --- | --- | --- |
| AI 全量 | `mvn -o -pl yudao-module-ai test` | **281 tests，F0/E0/S85** |
| 并发 IT | `mvn -o -pl yudao-server -Dtest='KnowledgeProbeIT,KnowledgeScaffoldIT' test` | **8 tests，F0/E0/S0**（探针 6 + 脚手架 2，审计 id 10625） |
| 预算测试稳定性 | 连续 3 次 `KnowledgeRecallOrchestratorBudgetTest` | 6/6 通过 ×3 |

---

## 续批十二 · 第 0 部分 审计字段接真实来源（完成，2026-12-05 02:30）

### 改动
- 新增 `AuditTraceContext`：trace 解析优先级 MDC `traceId` → OpenTelemetry `TracerUtils.getTraceId()`；取不到返回 `null`，**不生成假值**；`propagate(traceId, callable)` 用于工作线程透传并在 finally 恢复，防线程复用串号。
- `updateDeptScope` 审计写入改为真实来源：
  - `user_id` = 当前登录用户 id（`SecurityFrameworkUtils.getLoginUser()`），无登录态写 `0`；
  - `trace_id` = `AuditTraceContext.current()`；列为 `NOT NULL DEFAULT ''`，取不到写空串（语义等同 NULL，不造假值）；
  - `creator` 与 `user_id` 同源派生：有会话取昵称（缺省取用户 id），无会话写 `system:no-login-context`，**不伪造真实用户**；
  - `tenant_id` 保持上下文租户。
- 线程池路径：`KnowledgeRecallOrchestrator.RouteTask` 在请求线程捕获 traceId，`runTask` 内 `AuditTraceContext.propagate(...)` 显式透传并清理。

### 验收断言
| 场景 | 断言 | 结果 |
| --- | --- | --- |
| 真实会话（IT，登录 9506 + MDC traceId=it-trace-42） | 审计行 `user_id=9506`、`trace_id=it-trace-42`、`creator` 非系统标识、`tenant_id=1` | 通过 |
| 无上下文直调（单测） | `user_id=0`、`trace_id=''`（不造假值）、`creator=system:no-login-context` | 通过 |
| 有会话单测（昵称"张工"） | `trace_id` 取 MDC、`user_id=9506`、`creator=张工` | 通过 |

### 回归
- AI 全量：**283 tests，F0/E0/S85**
- `KnowledgeScaffoldIT`：**3 tests，F0/E0/S0**（含新增审计主体用例）

---

## 续批十二 · 第 1 部分 故障注入套件 14 例（完成，2026-12-05 02:50）

### 替身设计（契约与真实服务一致）
| 替身 | 形式 | 契约一致性 | 可编排能力 |
| --- | --- | --- | --- |
| 检索引擎（向量/关键词） | `FakeRetrievalService implements RetrievalService` | 返回三态 `RouteResult`；**受检异常按原类型抛出**（sneakyThrow，不包装不吞） | 延迟、异常类型（ConnectException/SocketTimeout/IOException）、空结果、部分结果、调用计数 |
| ES | 本地 `com.sun.net.httpserver.HttpServer` + 真实 `ElasticsearchIndexService`/RestClient | 真实 HTTP 状态码/头/body、真实客户端超时与断连行为 | 400/401/429/500/502/503/504、非法 JSON、缺 `hits.hits`、空数组、慢响应、断连 |
| DB | 真实 MySQL（脚手架）+ 临时触发器注入审计失败 | 真实事务与约束 | 审计 INSERT 必然失败；并发行锁 |

### 14 例逐例结果
| # | 场景 | 预期 | 实际 |
| --- | --- | --- | --- |
| 1 | 向量断连、关键词命中 | ALLOW + incomplete，failedSources=1/emptySucceeded=0，CONNECTION 可重试 | 通过 |
| 2 | 向量超时、关键词正常但空 | ERROR(RETRIEVAL_TIMEOUT)，failedSources=1、emptySucceeded=1，消息固定文案 | 通过 |
| 3 | 两路 5xx | ERROR(INFRA_UNAVAILABLE)，failedSources=2，retryable=true | 通过 |
| 4 | 权限排除 | DENY；引擎调用计数 **0** | 通过 |
| 5 | 版本不一致 | 该库整库跳过、另一库正常；不计失败、不置 incomplete | 通过 |
| 6 | 引擎延迟 1500ms > 内层读超时 300ms | RETRIEVAL_TIMEOUT，耗时 <1200ms（内层先于外层） | 通过 |
| 7 | 总 deadline 到 | 4 路全部记 RETRIEVAL_TIMEOUT，未启动/在飞均有显式原因 | 通过 |
| 8 | 取消中断后同池后续任务 | 第二轮正常成功，无陈旧中断位污染 | 通过 |
| 9 | 库不存在 / 多结果 | 前者 DENY 零引擎调用；后者 DATA_INCONSISTENT fail-closed 零引擎调用 | 通过 |
| 10 | DB 连接失败 / 未知异常 | 前者记 INFRA 不转空且零引擎；后者原样上抛 | 通过 |
| 11 | 审计写失败（真实触发器） | 版本不变、部门行不变、**无半条审计**（整体回滚） | 通过 |
| 12 | 5xx / 401 / 429 / 504 / 400 / 非法 JSON / 缺 hits / 空数组 / 断连 | 分别归 SERVER_ERROR / AUTH_FAILED(不可重试) / RATE_LIMITED / TIMEOUT / BAD_RESPONSE / BAD_RESPONSE / EMPTY_RESPONSE / 正常空 / INFRA_UNAVAILABLE | 通过（9 子例） |
| 13 | 池满 | OVERLOADED，retryable=true，不排队 | 通过 |
| 14 | TIMEOUT + CONCURRENT_MODIFICATION | 整体不可重试；即使有结果也 fail-closed | 通过 |

附：无内容泄露用例——异常消息=固定文案、异常 `toString`/摘要不含 query 与库名；审计侧不写操作日志。

### 修掉一个真实缺陷
`ConnectException` 原被通用 `IOException` 分支吞成 `cause=IO`；已改为优先判 `ConnectException`/`NoRouteToHostException` → `cause=CONNECTION`（指标与重试语义更准）。

### 回归
- AI 全量：**306 tests，F0/E0/S85**
- `KnowledgeScaffoldIT`：**4 tests，F0/E0/S0**（含审计失败回滚真实用例）
- `KnowledgeProbeIT`：**6 tests，F0/E0/S0**

---

## 续批十二 · 第 2 部分 步 5 回归与关任务 2（完成，2026-12-05 03:05）

### 执行记录（显式包含全部要求项）
| 项 | 命令 | 结果 |
| --- | --- | --- |
| 定向回归 + 故障注入套件 | `mvn -o -pl yudao-module-ai -Dtest='KnowledgePermissionServiceTest,KnowledgeFilterBuilderTest,KnowledgeRetrievalStateContractTest,RetrievalExceptionClassifierTest,RetrievalErrorMatrixTest,KnowledgeRetrievalOpenApiContractTest,KnowledgeRetrievalExceptionHandlerTest,SecurityAuditLoggingTest,RetrievalBudgetPropertiesTest,KnowledgeRecallOrchestratorBudgetTest,KnowledgeFaultInjectionTest,ElasticsearchFaultInjectionTest,KeywordRetrievalServiceTest,AiKnowledgeRerankTest' test` | **132 tests，F0/E0/S0** |
| AI 模块全量 | `mvn -o -pl yudao-module-ai test` | **306 tests，F0/E0/S85** |
| 实活探针 | `mvn -o -pl yudao-server -Dtest=KnowledgeProbeIT test` | **6 tests，F0/E0/S0** |
| 集成脚手架（含并发 IT、审计回滚、审计主体） | `mvn -o -pl yudao-server -Dtest=KnowledgeScaffoldIT test` | **4 tests，F0/E0/S0** |
| 两者合跑 | `-Dtest='KnowledgeProbeIT,KnowledgeScaffoldIT'` | **10 tests，F0/E0/S0** |

### 任务 2 关项依据
- 权限公式唯一实现、安全字段库中权威、三命名空间码表、三态裁决、双层超时、有界线程池、审计真实主体与 trace、14 例故障注入全过。
- `arch-upgrade-issues.md` 中 **ISSUE-101 已落字 CLOSED（权限公式与双引擎接入部分）**，并注明 alias/同步部分转 C、Milvus 集合元数据转任务 4。

---

## 续批十二 · 第 3 部分 梳理小项（完成，2026-12-05 03:20）

### (a1) 召回参数对表
定版口径：每个授权库、关键词与向量两路**各 topK=20**，按分段去重，RRF 融合，`gte-rerank-v2` 精排**取前 5** 送生成。

| 参数 | 定版口径 | 现行代码/配置 | 差异 |
| --- | --- | --- | --- |
| 送生成条数（每库） | 5 | `ai_knowledge.top_k = 5`（4 个库均为 5） | 一致 |
| 每路召回条数 | 20 | `candidateK = topK × RERANK_RETRIEVAL_FACTOR(4) = 5 × 4 = 20`（`AiKnowledgeSegmentServiceImpl:314`） | 一致（由系数派生） |
| 向量路 topK | 20 | 同上 `candidateK` 传入 `VectorRetrievalService` | 一致 |
| 关键词路 topK | 20 | 同上 `candidateK` 传入 `KeywordRetrievalService`（MySQL FULLTEXT / ES 同值） | 一致 |
| 去重 | 按分段 | `RrfFusionService` 以 segmentId 为键合并；`finishSearch` 用 segmentMap 逐 id 取一次 | 一致 |
| 融合 | RRF | `RrfFusionService` k=60 | 一致 |
| 精排 | gte-rerank-v2 取前 5 | `DashScopeRerankOptions.withTopN(topK=5)`，模型取 `ai_model` 中启用的 rerank 配置 | 一致 |
| 重排失败降级 | 保持融合原序 | try/catch 保留 fused 顺序，不置 incomplete | 一致 |

结论：**无差异，未改代码**（88 题终验在第 8 部分执行）。

### (b) 配额扣减口径核实（只交结论，不改代码）
- 事实：`AiChatQuotaService.checkAndIncrement` 使用 Redis **原子 `INCR`** 后判超限（`count > dailyQuota` 抛 `CHAT_DAILY_QUOTA_EXCEED`），首次计数设置 2 天过期。
  - Redis key：`ai:quota:{tenantId}:{yyyyMMdd}:{userId}`；自然日按应用时区（Asia/Shanghai）；默认上限 `yudao.ai.guardrails.daily-quota=200`。
  - 属“**原子扣减、后判超限**”，不是“先查余量再扣”，因此**不做改造**。
  - Redis 不可用：fail-closed（`CHAT_QUOTA_UNAVAILABLE`），不降级放行。
- 观察（不构成改造项）：超限后计数会继续自增（已超限不影响拦截结果）；模型调用失败不回退额度。若产品需要“失败不计次”，属口径变更，登记后续批次再议。
- 代码证据：`yudao-module-ai/.../service/chat/guard/AiChatQuotaService.java:44-58`。

### (c) 预占超时释放
已登记 `arch-upgrade-issues.md` **ISSUE-111（阶段二候选，仅登记不实现）**：现有确认卡片模式无预占，若后续改为限时预占需 @Scheduled 扫描释放并通知。

---

## 续批十二 · 第 4 部分 模型分工评测小批（pilot 完成，go/no-go 未通过，2026-12-05 04:05）

> 本部分只跑离线评测脚本直调百炼兼容模式 API；**未改在线管线代码、未改 48082 的 ai_model 配置**。密钥只在内存/临时文件使用，未打印、未入库、已删除临时文件。

### ① 题集冻结
- 430 题（原 90 题全保留 + 模板扩充），动作分布 knowledge_qa 110 / data_query 110 / doc_flow_guide 50 / out_of_scope 110 / need_clarify 50；关键类（越界拒答、数据查询）均 ≥100。
- 分层 dev 172 / test 258；冻结 sha256 `4e551ea8e474c0771985f3e5195f3ec3ecdceb48ce0d882f92fe8e1ddee5e9d9`（`intent-eval-questions-frozen.json`）。

### ② 意图模式实测（qwen3.8-flash，dev 抽样 25 题 × 3 次 = 150 调用，温度 0，enable_thinking=false）
| 指标 | function_call | json_schema |
| --- | --- | --- |
| 首次可解析率 | 100% | 100% |
| 首次 schema 合格率 | 98.67% | **100%** |
| 枚举合法率 / 字段完整率 / 额外文本率 | 98.67% / 98.67% / 0% | 100% / 100% / 0% |
| macro-F1 | 0.5654 | 0.4995 |
| 3 次 intent 一致率 / 完整一致率 | 96% / 44% | 92% / 48% |
| p50 / p95 | 1182 / 1871ms | **975 / 1503ms** |

胜出模式：**json_schema**（结构化合格率与延迟更优）。成本估算 ¥0.026。

### ③ 生成对比（6 题，盲评，A/B 随机换序）
| 模型 | correctness | faithfulness | format | p50 |
| --- | --- | --- | --- | --- |
| qwen3.8-flash | 1.667 | 1.667 | 2.0 | 1167ms |
| deepseek-v4.1-flash | **1.833** | **2.0** | 2.0 | 1065ms |

上下文按现链路 MySQL 关键词路 SQL 取前 5 段并冻结（`gen-eval-contexts-frozen.json`）；样本仅 6 题，**不做非劣效结论**。

### ④ 决策卡
`out/overnight-work/model-routing-decision-card.md`：**go/no-go 未通过**——macro-F1 0.50–0.57 ≪ 0.90、p95 1.5–1.9s ≫ 300ms、test 集未跑、生成非劣效未判 → **阶段三不启用**；回退规则与阈值口径已写入卡片备后续批次。

### 产物
`intent-eval-questions-frozen.json` + `.sha256`、`intent-eval-raw-qwen3.8-flash.jsonl`、`intent-eval-summary-qwen3.8-flash.json`、`gen-eval-contexts-frozen.json`、`gen-eval-answers.json`、`gen-eval-judge.json`、`gen-eval-summary.json`、`price-snapshot.json`、`model-routing-decision-card.md`。

### 选型冻结门禁（第 4 部分后）
| 项 | 冻结值 |
| --- | --- |
| 聊天模型 | `qwen3.8-flash`（判定批赢家；deepseek-v4.1-flash 仅作生成对比候选） |
| 意图模型与模式 | 未冻结（go/no-go 未过，阶段三不启用） |
| embedding 模型/维度 | `text-embedding-v3` / 1024 |
| rerank 模型 | `gte-rerank-v2` |
| 关键参数 | 每库每路 topK=20、融合 RRF k=60、精排 topN=5、送生成 5（与第 3 部分对表一致） |

临时评测资源（解密密钥临时文件）已删除，未进入仓库。

---

## 续批十二 · 第 5 部分 任务 3 ES 元数据与别名（完成，2026-12-05 05:10）

### 改动
- `RetrievalEngineProperties` 新增 `esIndexV2=tuopu_kb_seg_v2_20261205`、`esReadAlias=tuopu_kb_seg_read`；旧 `esIndex` 保留（不删，可回滚）。
- `ElasticsearchIndexService` 重写：
  - v2 映射：`dept_all`(boolean)、`dept_ids`(long[])、`permission_version`(long)、tenant/knowledge/doc/chunk/status；
  - 写入元数据**取库中现值**（`ai_knowledge.dept_scope_mode/perm_version` + `ai_knowledge_dept`），库不存在则跳过并告警（宁可不索引，也不写错权限）；
  - **删除 `dept_scope="ALL"` 占位常量**（精确 grep `put("dept_scope"` = 0 命中）；
  - 读路径：别名存在 → 经别名；否则回退旧索引；
  - 查询签名改为接收统一 `KnowledgeFilter`，过滤条件由 `EsFilterTranslator` 生成（ALL 用 `dept_all=true`，CUSTOM 用 `terms dept_ids`），强制 tenant/knowledge/版本/状态；
  - `searchInIndex/count/switchAlias` 供迁移与校验使用。
- `EsFilterTranslator`：ALL 语义显式 `dept_all:true`；`KeywordRetrievalService` 的 ES 分支改传 filter。

### 迁移执行（真实 ES 8.15.3）
| 步骤 | 结果 |
| --- | --- |
| 建 v2 索引 | `tuopu_kb_seg_v2_20261205` 建成，ngram 2-3 |
| 灌数 | 源库 143 段 → 索引 143 文档（`source=143 / indexed=143 / count=143`） |
| 字段抽样 | `chunk_id, content, dept_all, dept_ids, doc_id, knowledge_id, permission_version, status, tenant_id`（**无 dept_scope**） |
| 别名 | `tuopu_kb_seg_read` → v2；别名读命中 5 条（KB3） |
| 旧索引 | `tuopu_knowledge_segment` 保留 143，不删 |
| 回滚演练 | alias 切回 v1 → count 143 正常；再切回 v2 → 正常（切换脚本原子、双向 200） |

### 语义一致性（同过滤、同题）
- **gold 命中 8/8、top1 一致 8/8**；集合完全相等 0/8（交集 2–4 条），归因见 **ISSUE-112**（评分器差异，非权限缺陷）。
- 逐条明细：`out/overnight-work/es-v2-migration-report.json`。

### 回归
- `ElasticsearchMetadataIT`：**3 tests，F0/E0**（别名读、真实元数据、无占位、gold 双路命中）
- AI 全量待第 9 部分统一重跑（本部分已跑相关单测：翻译器 9 + ES 故障注入 10 全过）

---

## 续批十二 · 第 6 部分 任务 4 Milvus 原生服务（完成，关 ISSUE-110，2026-12-05 06:20）

### 实现
- 新增 `MilvusNativeProperties`（`yudao.ai.retrieval.milvus.*`）：host/port、物理集合 `tuopu_kb_seg_native_v1`、读别名 `tuopu_kb_seg_read_milvus`、dim=1024、FLAT/COSINE、一致性 Strong（可配）。
- 新增 `NativeMilvusRetrievalService`：
  - **定版 schema**：`id`(Int64 主键，确定性=segment_id)、`vector`(FLOAT_VECTOR 1024)、`tenant_id`、`knowledge_id`、`dept_all`(Bool)、`dept_ids`(ARRAY<Int64>)、`perm_version`、`status`；`enable_dynamic_field=false`。
  - **确定性主键 upsert**，重复写不产生重复实体。
  - **读只走别名**（search/upsert 均以 alias 为 collection 名）。
  - **过滤在 topK 之前**：表达式由统一 `KnowledgeFilter` 生成（tenant/knowledge/perm/dept_all 或 `ARRAY_CONTAINS(dept_ids, d)` + status），作为 SearchParam 的 expr。
  - **失败不静默回退 simple**：客户端未就绪或任何 `R.status≠0` 都按 infra 契约抛 `RetrievalEngineException`。
  - **状态细分**（关闭 ISSUE-110）：RateLimit→限流、PermissionDenied→鉴权、Illegal*→格式错、其余→不可用；不再依赖“未知”归并。
- 接线：`vector-backend=milvus` 时 `VectorRetrievalService` 委托原生服务；`simple` 时保持旧行为（默认未动）。
- 新增 `AiModelService.getEmbeddingModel(id)`（原生查询向量化需要）。

### 验证
| 用例 | 断言 | 结果 |
| --- | --- | --- |
| ALL 库 dept_all=true | 命中 fixture A | 通过 |
| CUSTOM dept_ids=[20004] | A（dept_all=true）被过滤、B（数组含 20004）命中 | 通过 |
| 其它 knowledge_id | 0 命中（知识库隔离） | 通过 |
| perm_version 不符 | 0 命中（版本 fail-closed） | 通过 |
| 读走别名 | 集合名=alias，与物理集合名不同 | 通过 |
| **双引擎一致性** | KB3 全量入原生集合后，8 条 gold 在 MySQL 与原生 Milvus top5 均命中 | **8/8 通过** |
| 状态码细分 | 49/3/Illegal*/未知 各自映射 | 5/5 通过 |

- `NativeMilvusIT`：**6 tests，F0/E0**；fixture 按 id/知识库删除，**未 drop 集合、未改别名指向**。
- ISSUE-110 已在问题清单落字 **CLOSED**。

---

## 续批十二 · 第 7 部分 C 别名重建与同步版本（部分完成，关 ISSUE-102，2026-12-05 07:30）

### 已实现
- `MilvusRebuildService` 状态机：`CREATED → WRITTEN → FLUSHED → INDEXED → LOADED → RECONCILED → ALIAS_VERIFIED → ALIAS_SWITCHED → VERSION_SYNCED`，任一步失败停在当前状态、**别名与旧集合不变**。
- 确定性主键 upsert（id=segment_id）：同一输入重复重建不产生重复实体（历史 143→162 的根因是 UUID 主键）。
- ISSUE-106 flush 纪律：串行 + 指数退避（base 10s、×2、上限 60s、最多 5 次、总 5 分钟），每次尝试记录 operation/collection/attempt。
- STRONG 对账：主键集合相等；缺失逐主键补写；多余显式 delete；对不齐写 `out/overnight-work/milvus-reconcile-dlq.jsonl` 并停在 WRITTEN。
- load 后轮询 `LoadState` 到 Loaded 再查询（Milvus 3.0 syncLoad 返回不代表可查）。
- 别名读验证：新客户端（目标集合直查，要求有命中）+ 旧客户端（生产别名可读）；切别名 create-or-alter 幂等；版本同步 `indexed_perm_version=perm_version`。
- 演练隔离：使用独立 fixture 集合与 fixture 别名 `tuopu_it_read`，**全程未触碰生产别名**（此前一次误切已用 `MilvusAliasRepairIT` 恢复并复查）。

### 验证（`MilvusRebuildIT`，4/4 通过）
| 用例 | 断言 | 结果 |
| --- | --- | --- |
| 全流程 | 状态到 VERSION_SYNCED；逻辑=物理；缺失 0、多余 0；版本差 0 | 通过 |
| 幂等 | 连续两次重建，逻辑数不变、缺失/多余仍为 0 | 通过 |
| 对账失败 | 幽灵主键 → 补写失败 → 死信文件产生 → 停在 WRITTEN | 通过 |
| 回滚演练 | fixture 新旧集合互切可逆，切回后仍可读，最终指向重建产物 | 通过 |

- AI 全量：**311 tests，F0/E0/S85**。

### 未完成（登记 ISSUE-113，明确不计入完成）
- 增量同步的排序键/持久化水位/tombstone/落后版本拒绝；
- code-8 限流**注入式**测试（仅实现退避逻辑与真实 flush 日志）；
- compact 终态轮询后的物理实体数报告（当前仅 flush 后 row_count）。

### ISSUE 状态
- **ISSUE-102 CLOSED**（重建/幂等/别名切换/回滚已落地；同步侧拆 ISSUE-113）。

---

## 续批十二 · 总回报（2026-12-05 07:50）

### 各部分状态
| 部分 | 内容 | 状态 | 提交 |
| --- | --- | --- | --- |
| 0 | 审计字段接真实来源 | **完成** | `968eccd6` |
| 1 | 故障注入套件 14 例 | **完成** | `ab760fb2` |
| 2 | 步 5 回归、关任务 2 / ISSUE-101（公式与接入） | **完成** | `83955512` |
| 3 | 召回参数对表、配额口径核实、预占登记 | **完成** | `acd15ccd` |
| 4 | 模型分工评测（pilot） | **完成（pilot 级；go/no-go 未通过，阶段三不启用）** | `5cfb3fb0` |
| 5 | 任务 3 ES 元数据与别名 | **完成** | `231f6216` |
| 6 | 任务 4 原生 Milvus（关 ISSUE-110） | **完成** | `5f8d13b9` |
| 7 | C 别名重建与同步版本（关 ISSUE-102） | **部分完成**（重建/对账/别名/回滚已过；增量同步四项转 ISSUE-113） | `39de4c9e` |
| 8 | 召回终验与基线冻结 | **未执行（时间/预算上限）** | — |
| 9 | 双引擎探针矩阵 + 延迟补测 | **未执行（时间/预算上限）** | — |

### 未关 ISSUE
- **ISSUE-103（延迟未按 20/30 次口径补测）**：OPEN —— 第 9 部分未执行。
- **ISSUE-106（Milvus flush 限流）**：OPEN —— 退避纪律已实现并在重建中生效，但“code 8 注入式测试”未做（ISSUE-113）。
- **ISSUE-107/108/109**：挂起（功能/产品/前端项，非本批范围）。
- **ISSUE-111**：阶段二候选（预占超时释放，仅登记）。
- **ISSUE-112**：双引擎 topK 集合差异（已知差异，gold/top1 一致）。
- **ISSUE-113**：增量同步排序键/水位/tombstone/落后拒绝、code-8 注入、compact 终态报告 —— 未实现。
- **ISSUE-114**：第 8/9 部分未执行。

### 收口门禁逐项自检
| 项 | 结果 |
| --- | --- |
| ISSUE-101 关闭 | ✅（公式与双引擎接入） |
| ISSUE-102 关闭 | ✅（重建/幂等/别名/回滚） |
| ISSUE-103 关闭 | ❌ OPEN（第 9 部分未执行） |
| ISSUE-106 关闭 | ❌ OPEN（注入式测试未做） |
| ISSUE-110 关闭 | ✅（原生 R.getStatus() 细分） |
| 第 0 部分证据在报告内 | ✅（审计主体两场景 + IT） |
| 双引擎探针矩阵全过 | ❌ 未执行（仅抽样 gold 8/8） |
| 专项全绿 | ✅ 已实现的专项全绿（错误映射/超时/故障注入/并发/探针/脚手架） |
| AI 全量回归（第 9 部分后重跑） | ⚠️ 最后一次为第 7 部分后：**311 F0/E0/S85**；第 9 部分未执行，无“之后重跑” |
| 红线 diff 零 | ✅（erp 模块零改动，红线函数零 diff） |
| 三开关默认未动 | ✅（`mysql`/`simple`/`java`，配置默认值未改） |

### 结论
**收口门禁未通过**：因第 8/9 部分未执行，ISSUE-103/106 仍开。按无人值守条款在此停下等主审签收，**不进入阶段二**；VM 保持开机，未做任何关停。

### 安全与清理
- 测试中一次误切生产 Milvus 别名已用 `MilvusAliasRepairIT` 恢复到 `tuopu_kb_seg_native_v1` 并复查；重建演练此后全程使用独立 fixture 别名。
- 临时解密密钥文件已删除；评测脚本与产物在 `out/overnight-work/`，报告与日志中无密钥。
- fixture 集合 `tuopu_kb_seg_it_rebuild` 已删除；`tuopu_kb_seg_it_rebuild_old` 在演练 finally 中删除。

---

## 续批十三 · 第 0 部分 别名事故复盘与前置核验（完成，2026-12-05 08:20）

### 1. 只读核验（生产 alias）
命令（只读，不含任何 create/alter/drop/upsert/delete）：
`mvn -o -pl yudao-server -Dtest=MilvusAliasSnapshotIT test`

| 项 | 值 |
| --- | --- |
| 别名 | `tuopu_kb_seg_read_milvus` |
| 指向集合 | **`tuopu_kb_seg_native_v1`**（符合预期） |
| 加载状态 | `LoadStateLoaded` |
| 可读性抽查（STRONG，tenant_id==1，topK=1） | `searchStatus=0`，hits=0 |
| 集合清单 | `insurance_collection222, insurance_collection, tuopu_knowledge_segment, tuopu_kb_seg_native_v1, langchain_collection` |

- 快照文件：`out/overnight-work/milvus-alias-snapshot.json`
  `{"alias":"tuopu_kb_seg_read_milvus","target":"tuopu_kb_seg_native_v1","loadState":"LoadStateLoaded","searchStatus":0,"searchHits":0,"collections":5}`
- 说明：hits=0 是**预期**——生产默认 `vector-backend=simple`，原生集合仅用于探针，探针 fixture 已按 id 清理；集合“可读”由 searchStatus=0 证明。
- 环境事实：批次开始时 VM 处于关机（端口“可连”系 FlClash 假接受），已启动 VM 并用 `ES=200` 确认就绪；本批结束前不关。

### 2. 事故入账
`arch-upgrade-issues.md` 新增 **INCIDENT-001**：时间线、根因（演练别名与生产别名混用 + 清理顺序错误 + 缺硬规约）、影响评估（悬空事实成立；因默认 simple 故线上检索无实际影响）、修复与复查证据（`MilvusAliasRepairIT` + 本部分只读快照）、五条防再发规约。

### 3. alias 硬规（本批生效，写入报告与问题清单）
1. 生产 alias **只读**：一切 alias 切换/重建/回滚演练只用 fixture 别名 `tuopu_it_*`；
2. 确需生产 alias 操作 → 立即硬停、留断点、等主审裁定；
3. 任何切换必须 `finally` 恢复，并断言恢复后指向等于原指向；
4. 先恢复别名，再删 fixture 集合；
5. fixture 一律 `tuopu_it_` 前缀。

### 后续部分的前置状态提示
- 第 3/4 部分需要四路评测，其中 Milvus 向量路当前集合**无业务数据**（0 条），执行前需先把 KB 数据写入原生集合（走重建服务，使用 fixture 别名或生产集合按主审裁定）。
- 第 0 部分无生产写入、无 alias 变更。

---

## 续批十三 · 第 1 部分 全量评测补跑与冻结门禁回溯（完成，2026-12-05 10:20）

### 交付物清单
| # | 交付物 | 路径 |
| --- | --- | --- |
| 1 | 选型冻结记录（含参数哈希） | `out/overnight-work/selection-freeze.md` / `.json`（sha256 `a86d45f8…283e`） |
| 2 | 意图原始结果（test 全量） | `intent-eval-raw-qwen3.8-flash-test.jsonl`（1548 条）、`intent-eval-summary-qwen3.8-flash-test.json` |
| 3 | 生成原始结果（test 全量） | `gen-eval-answers-test.json`（162 题 × 2 模型 × 3 次）、`gen-eval-contexts-test.json` |
| 4 | 评分记录（盲评 + 20% 双评） | `gen-eval-judge-test.json`（194 条，双评 32） |
| 5 | 价格快照 | `price-snapshot.json`（2026-12-05，含口径说明） |
| 6 | 决策卡 v2 | `out/overnight-work/model-routing-decision-card-v2.md` |

### 冻结门禁回溯
- 补记续批十二**不符合项**：未先落字选型冻结记录即进入第 5/6 部分；已在本记录中说明影响（实现未依赖临时参数，不返工），并明确后续“先冻结、后实现”。

### 关键结果
- 意图（258 题 × 3 次）：json_schema schema 合格率 **100%**、macro-F1 **0.6596**、p95 **1407ms**；function_call schema 99.61%、F1 0.6907、p95 1712ms。
  - 门禁：schema ≥99% ✅；macro-F1 ≥0.90 ❌；p95 ≤300ms ❌。
- 生成（162 题 × 2 模型 × 3 次，盲评）：qwen 1.809/1.488/1.951（p50 1625，p95 3611）；deepseek 1.932/1.827/1.938（p50 1051，p95 1940）。
  - 非劣效成立且质量更优；但 deepseek 生成成本 ¥0.4464 vs qwen ¥0.3015。
- 成本总账：本部分 **¥1.0493**；新方案净节省率 **−72.4%**（成本上升）→ 成本门禁未达。
- **决策：证据充分、阶段三不启用模型意图与分工路由**（不沿用 pilot 的 no-go 表述）。

### 环境与合规
- 评测只直调百炼兼容模式；密钥仅在临时文件，**未打印、未入库**，跑完即删。
- 未改在线管线代码、未改 48082 的 ai_model 配置、未改三开关默认值。
- VM 保持开机。

### 第 1 部分记录修正（主审验收意见）
1. **成本口径**：新方案总成本 = 意图调用 ¥0.0735 + 生成 ¥0.4464 = **¥0.5199**；基线 = qwen 单模型全程 **¥0.3015**（规则意图无 API 成本）。**“−72.4%”即成本上升 72.4%**。
2. **双评一致性**：32 条双评、192 个维度对，逐维完全一致率 **85.94%**，平均绝对差 **0.1615**（0/1/2 分制），最大差 2。
3. **决策卡补充**：分工路由不启用是**意图与生成替换双双未过门禁**的联合结果（意图 F1/p95 未达；生成替换在成本优先口径下净成本 +72.4% 未达），非仅意图单项。

---

## 续批十三 · 第 2 部分 ISSUE-113 / ISSUE-106 收口（完成，2026-12-05 10:55）

### 1. 增量同步三项（ISSUE-113）
实现：`MilvusSyncService` + 两张表（`sql/mysql/upgrade/20261205_kb_milvus_sync.sql`）
- `ai_kb_milvus_sync_watermark`：唯一键 `(tenant_id, knowledge_id)`，存 `perm_version / segment_updated_at / event_id`。
- `ai_kb_milvus_tombstone`：唯一键 `segment_id`，含 `expire_time`（保留 7 天）。

| 用例 | 断言 | 结果 |
| --- | --- | --- |
| 乱序到达 | 先 perm=2 生效，后到 perm=1 → `STALE_REJECTED`，水位不回退 | 通过 |
| 重复幂等 | 同键再次到达 → `DUPLICATE_IGNORED`，水位表仍 1 行 | 通过 |
| 删除传播 | DELETE → 墓碑写入 + Milvus 实体删除 + 水位推进（STRONG 轮询到 0 行） | 通过 |
| 重启恢复 | 新建 service 实例从 DB 读回水位，旧事件仍被拒 | 通过 |
| 落后拒绝记录方式 | 返回 `STALE_REJECTED` + WARN 日志含 `watermark=(perm,updatedAt,eventId)` | 通过 |
| fixture 隔离 | 同步目标为 `tuopu_it_sync_read`，非生产别名 | 通过 |

- tombstone 策略：默认 7 天过期，`purgeExpiredTombstones()` 清理；整库重建后旧集合保留供回滚，新集合生效前墓碑仍有效。
- `MilvusSyncIT`：**6 tests，F0/E0/S0**，仅用 fixture 集合/别名，**未触碰生产别名**。

### 2. ISSUE-106 关闭验证
- flush 纪律：串行 + 指数退避（base 10s、×2、上限 60s、最多 5 次、总 5 分钟），记录 `operation/collection/attempt`。
- **code-8 注入**（`MilvusFlushDisciplineTest` 3 例）：
  - 两次 RateLimit 后成功 → 3 次尝试，退避 50+100ms；
  - 连续限流达上限 → 抛错（不静默成功）；
  - 退避序列 10s/20s/40s/60s/60s。
- compact 终态：`compactAndWaitTerminal` 轮询到 `Completed` 后才采集 `row_count`；`MilvusRebuildIT` 断言
  `compactTerminal=true` 且**逻辑=物理**（4 tests 全过，独立 fixture 别名）。

### 3. 第 1 部分记录修正（三项）
1. 成本口径：新方案 **¥0.5199**（意图 ¥0.0735 + 生成 ¥0.4464）vs 基线 qwen 全程 **¥0.3015**；**−72.4% 即成本上升 72.4%**。
2. 双评一致性：32 条 / 192 维度对，完全一致率 **85.94%**，平均绝对差 **0.1615**，最大 2。
3. 决策卡：路由不启用系**意图与生成替换双双未过门禁**的联合结果。

### 4. ISSUE 状态
- **ISSUE-106 CLOSED**、**ISSUE-113 CLOSED**（关闭证据见问题清单）。

### 5. 回归
- AI 全量：**314 tests，F0/E0/S85**。
- 环境：Redis 6379 在本批开始时不在运行，已启动本机实例；VM 保持开机。

---

## 续批十三 · 第 3/4 部分 fixture 数据预备回报（待主审确认，2026-12-05 11:05）

> 按第 0 部分裁定执行：**只写 fixture（`tuopu_it_` 前缀），生产集合零写入、生产别名只读**。

### 1. 资源登记
| 项 | 值 |
| --- | --- |
| fixture 集合 | `tuopu_it_eval_kb` |
| fixture 别名 | `tuopu_it_eval_read` |
| 数据量 | **143 条**（与源库 143 一致） |
| embedding | `text-embedding-v3`，dim=1024（冻结值） |
| 索引 / 度量 | `FLAT` / `COSINE` |
| 登记文件 | `out/overnight-work/milvus-fixture-registry.json` |
| 清理方式（收口后） | `dropAlias(tuopu_it_eval_read)` → `dropCollection(tuopu_it_eval_kb)`；生产集合不动 |

### 2. schema / 索引 / metric 与生产集合 diff（逐项）
| 项 | 生产 `tuopu_kb_seg_native_v1` | fixture `tuopu_it_eval_kb` | 一致 |
| --- | --- | --- | --- |
| 字段序列 | id(Int64,PK) / vector(FloatVector,1024) / tenant_id / knowledge_id / dept_all(Bool) / dept_ids(Array\<Int64\>) / perm_version / status | 完全相同 | ✅ |
| 索引描述 | `vector/metric_type=COSINE&params={}&index_type=FLAT` | 相同 | ✅ |
| diff 结果 | `fieldsEqual=true`、`indexEqual=true`、`diffDetail=无` | — | ✅ |

**发现（记录，不改代码）**：原生集合 schema **不含 `doc_id`**（生产集合同样没有），段→文档映射由 MySQL `ai_knowledge_segment.document_id` 负责；预备脚本最初按多维字段写入 `doc_id` 被 Milvus 以 `field doc_id not exist` 拒绝，已改为与生产 schema 严格一致。

### 3. 143 条计数与字段清单
- 源库查询：`ai_knowledge_segment JOIN ai_knowledge`（tenant=1、未删除、status=0）→ **143 条**；灌入 **143 条**；fixture 查询 **143 行**。
- 每条携带全标量：`tenant_id`、`knowledge_id`、`dept_all`、`dept_ids`（ALL 为空数组 / CUSTOM 为部门数组）、`perm_version`、`status`；另含主键 `id` 与 `vector`。
- 抽查 5 条按全字段查询成功（status=0，rows=5）。

### 4. STRONG 已知 query 抽查
- query：`# 销售订单录入规范（T`（gold 段 `241` 的前 12 字），knowledge_id=3、perm_version 取库中值、`dept_all=true`、`status=0`。
- 结果：`hits=[241, 368, 375, 381, 369]`，**gold 241 命中**（STRONG 一致性）。

### 5. 启动日志实际 alias 断言（无 fallback）
- 预备进程日志：`[fixture-prep] effective alias=tuopu_it_eval_read productionAlias=tuopu_kb_seg_read_milvus (production NOT written)`。
- 代码级断言：`assertNotEquals(properties.getAlias(), FIXTURE_ALIAS)`；`MilvusSyncIT#usesFixtureAliasOnly` 亦断言同步目标为 fixture 别名、非生产别名。
- 生产别名只读复核（预备后）：`tuopu_kb_seg_read_milvus → tuopu_kb_seg_native_v1`、`LoadStateLoaded`、`searchStatus=0`，与第 0 部分快照一致（仅集合数 5→6，多的正是 fixture）。

### 6. 生产零写入证据
- 生产集合行数：预备前 **0**、预备后 **0**（`prodWriteZero=true`）；全过程仅对生产集合执行 describe/query（只读）。
- 生产别名未切换、未写入。

### 7. 偏差与重试记录
- embedding 批量调用出现一次网关层 `application/octet-stream` 响应 → 改为**每批 5 条 + 最多 4 次退避重试**，全部成功。
- fixture 集合未加 `doc_id` 字段（见第 2 节发现），与生产 schema 严格一致。

### 结论
fixture 数据预备**满足全部效度条件**；第 3 部分开跑前等待主审确认。确认后我将以该 fixture 别名跑 88 题四路终验，并在收口时按登记清理。

---

## 续批十三 · 第 3 部分 88 题终验与基线冻结（**劣化停机回报**，2026-12-05 11:40）

### 0. 口径事实（先说明，避免误判）
- 仓库内可复现的 gold 题只有 **60 道**（`retrieval-questions.json`，均带 `expectedSegmentId`）。续批十二的“88 题”= 60 gold + 28 跨库题，**跨库 28 题的 gold 标注未入库**（stage1 CSV 只有布尔，没有 expectedSegmentId），无法复核。
- 因此本部分实测为 **60 道 gold × 四路**，并以阶段一同一 60 题的基线（60/60）对比。

### 1. 四路结果（top20 取 top5 命中，原始结果 `part3-four-path-eval.json`）
| 路 | hit@5 | hit@20 | 基线 hit@5 | p50/p95 | 判定 |
| --- | --- | --- | --- | --- | --- |
| MySQL 关键词 | **58/60** | 60/60 | 60/60 | 0/1ms | 劣化 |
| ES 关键词（v2 别名） | **59/60** | 60/60 | 60/60 | 19/35ms | 劣化 |
| simple 向量 | **59/60** | 59/60 | 60/60 | 194/460ms | 劣化 |
| Milvus 原生向量（fixture 别名） | **59/60** | 60/60 | 60/60 | 167/484ms | 劣化 |

**按“劣化即停、不许自行调参”规则：已停在此处，未做任何参数调整。**

### 2. 劣化的口径解释（供主审定裁，不作为放行理由）
- 阶段一基线是**端到端 chat 链路**（双路 RRF 融合 + gte-rerank 取前 5）的命中；本次测的是**单路 top5**（未融合、未重排）。
- 单路 top5 比端到端 top5 更严格（融合/重排可能把第 6–20 位的 gold 提上来），因此 58–59/60 不等于端到端劣化。
- 但本部分**不能据此宣称未劣化**：需要按端到端口径（融合+重排）重测，属下一步动作，须主审先裁定口径。

### 3. 交付的补证四项
① **143 条全量质量断言**（`milvus-fixture-prep-report.json` → `qualityAssertions`）：
`rows=143, uniqueIds=143, blankVector=0, badTenant=0, badKnowledge=0, badPerm=0, badStatus=0, deptAllRows=143, customRows=0, deptSemanticViolation=0`
（说明：当前 4 个库均为 ALL，CUSTOM 分支未被真实数据触发，仅由代码分支与单测覆盖。）

② **embedding 重试收口**：29 批（28×5 + 1×3），最终 upsert **143**，向量缓存 **143** 条，无漏批；网关 `application/octet-stream` 抖动由“每批 5 + 最多 4 次退避”消化；批次清单在 `embeddingBatches`。

③ **生产只读快照（前后各一次）**：
- 前：`{"alias":"tuopu_kb_seg_read_milvus","aliasTarget":"tuopu_kb_seg_native_v1","prodRowsSampled":0,"configHash":"d84497f4…e460"}`
- 后：同前（见 `part3-four-path-eval.json.snapshotAfter`）；生产别名未切、生产集合 0 行未写入。

④ **基线冻结包**：`out/overnight-work/part3-baseline-freeze.json`
绑定：commit `47e8655d`、fixture（`tuopu_it_eval_kb`/`tuopu_it_eval_read`/143）、embedding（`text-embedding-v3` dim=1024 + 冻结记录哈希）、schema/index 哈希 `20c557de…2308`、60 题文件 sha256 `323531c0…d7c3`、四路配置与阈值（candidateK=20/RRF k=60/rerank topN=5/阈值 0.5）、结果文件 sha256 `68c84647…2630`、前后快照。
`verdict=STOPPED_DEGRADED_PENDING_RULING`，未冻结为“达标基线”。

### 4. 停机状态与下一步（等主审裁定）
- 未改任何参数、未切生产别名、未写生产集合；fixture 保留待用（登记在册）。
- 待裁定的两个口径选项：
  A. 以**端到端**（RRF+重排 top5）口径重测 60 题四路，再与 60/60 基线对比；
  B. 接受**单路 top5** 作为新基线口径，并按 58–59/60 判定是否可接受。
- 未获裁定前不进入第 4 部分（延迟补测与探针矩阵）。

---

## 续批十三 · 第 3 部分（裁定 A 重测）：端到端四组合终验与基线冻结（完成，2026-12-05 12:10）

### 1. 停机定性更正
主审裁定：前次“劣化”定性改为**「口径不一致、无法确认达标之保守停机」**；单路 top5 结果保留为诊断附录
（`part3-four-path-eval.json`，58–59/60），**不作为劣化结论**。

### 2. 端到端重测（协议与冻结记录一致，未调参）
管线：双路召回（candidateK=20）→ RRF(k=60) → `gte-rerank-v2` topN=5；60 道可复现 gold。

| 组合 | hit@5 | hit@20 | p50 | p95 |
| --- | --- | --- | --- | --- |
| MySQL 关键词 × simple 向量 | **60/60** | 60/60 | 494ms | 882ms |
| ES 关键词 × simple 向量 | **60/60** | 60/60 | 460ms | 753ms |
| MySQL 关键词 × Milvus 向量 | **60/60** | 60/60 | 535ms | 1047ms |
| ES 关键词 × Milvus 向量 | **60/60** | 60/60 | 490ms | 1032ms |

- 四组合全部满额，**基线已冻结**：`out/overnight-work/part3-baseline-freeze-v2.json`，`verdict=FROZEN_BASELINE_60GOLD_ENDTOEND`。
- 绑定项：commit `6d0f3711`、fixture（`tuopu_it_eval_kb`/`tuopu_it_eval_read`/143）、embedding（`text-embedding-v3` dim=1024 + 冻结哈希）、
  schema/index 哈希 `20c557de…2308`、60 题 sha256 `323531c0…d7c3`、协议与阈值、结果 sha256 `4b571839…b84b`、生产行数前后均 0。
- Milvus 路只读 fixture 别名；生产别名全程未切（`prodRowsBefore/After=0`）；测试后开关恢复 `mysql/simple`。

### 3. 口径收窄双轨标注（ISSUE-115）
- 60 道 gold：可复现、本批 60/60 × 4 组合。
- 28 道跨库题：仅历史布尔、无可复核证据，**不并入 88/88 宣称**。
- 报告与问题清单均已标注，历史“88/88”不再作为本批验收依据。

### 4. 结论
第 3 部分**达标**，基线冻结完成，放行第 4 部分（探针矩阵 + 延迟补测）。

---

## 续批十三 · 第 4 部分 测前登记（延迟门禁与冻结包提交对齐，2026-12-05 12:25）

### 1. 延迟门禁（**测前写死，测后不得改线**）
| 项 | 判定规则 | 参照基线 |
| --- | --- | --- |
| 测量口径 | 每条路由：60 道 gold 题 ×（热身 2 次 + 测 30 次），单线程采样顺序记录，剔除热身 | — |
| p95 | **≤ 1500ms 且 ≤ 1.5 × 第 3 部分同路径端到端 p95**（两者同时满足；“≤ max(...)”写法有误，见勘误） | 第 3 部分端到端 p95：mysql+simple 882 / es+simple 753 / mysql+milvus 1047 / es+milvus 1032ms |
| p99 | **≤ 2500ms**（只记录，不作为门禁否决项；超出需在报告说明） | 同上 |
| 错误率 | **≤ 0.5%**（超时/异常/空结果异常均计错误；正常空结果不计） | 0 基线（第 3 部分无错误） |
| max | 仅记录，不设否决线 | — |

> 说明：ISSUE-103 记录阶段一**未产出** p95 基线，故采用“绝对阈值 + 相对第 3 部分端到端 p95 的 1.5 倍上限”双约束；该规则在本节写定后，后续结果只做对照，不回溯调整。

### 2. 冻结包 v2 提交引用对齐
- `part3-baseline-freeze-v2.json` 内 `commit=6d0f3711`：这是**产生四组合结果时的代码状态**（`EndToEndFourComboIT` 在该状态通过）。
- 结果文件 `part3-endtoend-four-combo.json` 与冻结包本身提交于 **`3bbc8bc7`**（`6d0f3711` 的后一个提交，仅追加文档与冻结包，**未改任何代码**）。
- 两者关系：`6d0f3711` = 代码与测量基线；`3bbc8bc7` = 证据归档提交。第 5 部分回归将在最终 HEAD 上重跑，届时以第 5 部分的 commit 为准。

---

## 续批十三 · 第 4 部分 探针矩阵 + 延迟补测（完成，关 ISSUE-103，2026-12-05 12:40）

### 1. 双引擎探针矩阵（`part4-probe-matrix.json`，sha256 `706cc6ae…a0`）
4 格 × 4 类过滤，逐格断言：

| 格 | ALL 正向 | 部门过滤 | 租户隔离 | 版本过滤 | 结果 |
| --- | --- | --- | --- | --- | --- |
| MySQL 关键词 × simple 向量 | ✅ | 权限层（段表无部门列） | ✅ 上下文 tenant=2 实测为空 | 权限层（builder） | 通过 |
| ES 关键词 × simple 向量 | ✅ | ✅ 引擎层 | ✅ 引擎层 | ✅ 引擎层 | 通过 |
| MySQL 关键词 × Milvus 向量 | ✅ | ✅ 引擎层 | ✅ 引擎层 | ✅ 引擎层 | 通过 |
| ES 关键词 × Milvus 向量 | ✅ | ✅ 引擎层 | ✅ 引擎层 | ✅ 引擎层 | 通过 |

**架构事实（记录）**：部门过滤在 MySQL/simple 路由由**权限层**保证（段表无部门列），ES/Milvus 在引擎层过滤；
MySQL 租户隔离经 `TenantContextHolder`（矩阵用 tenant=2 上下文实测为空），simple 向量路租户/版本同由权限层保证。
Milvus 侧一致性为 **Strong**（fixture 别名）。

### 2. 延迟补测（门禁测前写死；`part4-latency.json`，sha256 `1cf26584…2f`）
协议：60 道可复现 gold × 4 路由 ×（热身 2 + 测 30）= 7680 次；门禁 p95 ≤ max(1500, 1.5×基线)、p99 ≤2500ms（仅记录）、错误率 ≤0.5%。

| 路由 | 样本 | p50 | p95 | p99 | max | 错误率 | 门禁 p95 | 结果 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| mysql_keyword | 1800 | 0 | **1** | 1 | 8 | 0% | 1500 | 通过 |
| es_keyword | 1800 | 8 | **14** | 18 | 76 | 0% | 1500 | 通过 |
| simple_vector | 1800 | 179 | **516** | 586 | 1398 | 0% | 1500 | 通过 |
| milvus_vector | 1799 | 181 | **501** | 630 | 247240 | 0.052% | 1570 | 通过 |

- **矩阵全过 + 延迟双指标达标 → ISSUE-103 已关闭**。
- 单次 **247s 毛刺**（p99 之外、仅 1 次）已登记 **ISSUE-117**（非门禁否决项）：孤立长尾，疑似 embedding 网关停顿；
  外层 4s 总预算可兜底，后续用 trace 定位。

### 3. 88 题口径说明
按第 3 部分裁定，终验口径已收窄为 **60 道可复现 gold**；本部分复跑与第 3 部分一致（60/60 × 4 组合，见 `part3-endtoend-four-combo.json`），
**不再宣称 88/88**（ISSUE-115 双轨标注）。

### 4. Q26 ↔ L220 对账
主审提供 L220 原文：以 Q26 为题名（审核人+账期+税率三跳），检索 Top5 gold 全命中、生成漏答税率，定性生成侧纳入不全、非检索问题，风险已书面接受。
**对账成立**，`ISSUE-116` 已关闭并回引（该风险的唯一登记处）。

### 5. 归档
- 评测入口：`mvn -o -pl yudao-server -Dtest='ProbeMatrixAndLatencyIT' test`（矩阵 + 延迟同文件）
- 机器可读结果：`part4-probe-matrix.json`、`part4-latency.json`（sha256 如上）
- 开关：测试内临时改 properties，结束已恢复 `mysql` / `simple`；生产别名全程未切、生产集合未写。

### 3. 门禁表述勘误（2026-12-05，第 5 部分）
- 第 4 部分报告中曾将 p95 门禁写作“≤ max(1500, 1.5×基线)”，与预注册的**“≤1500ms **且** ≤1.5×基线”**不一致。
- 现勘误回预注册原文：**两项同时满足**。按更严读法复核第 4 部分数据：
  - mysql 1ms ≤1500 且 ≤1.5×882=1323 ✅；es 14 ≤1500 且 ≤1.5×753=1130 ✅；
  - simple 516 ≤1500 且 ≤1.5×882=1323 ✅；milvus 501 ≤1500 且 ≤1.5×1047=1571 ✅。
- **结论不变（全过）**；收口自检以预注册为唯一口径。

---

## 续批十三 · 第 5 部分 统一全量回归 + 收口门禁自检（完成，2026-12-05 13:20）

### 1. 逐项点名的回归结果
| 专项 | 命令 | 结果 |
| --- | --- | --- |
| AI 模块全量 | `mvn -o -pl yudao-module-ai test` | **316 tests，F0/E0/S85** |
| 实活探针 | `-Dtest=KnowledgeProbeIT` | **6 F0/E0/S0** |
| 集成脚手架（含并发 IT） | `-Dtest=KnowledgeScaffoldIT` | **4 F0/E0/S0** |
| 步 4 故障注入（14 例） | `KnowledgeFaultInjectionTest` 13 + `ElasticsearchFaultInjectionTest` 10 | **23 F0/E0**（模块全量内） |
| Milvus 重建 | `-Dtest=MilvusRebuildIT` | **4 F0/E0/S0** |
| 增量同步 | `-Dtest=MilvusSyncIT` | **6 F0/E0/S0** |
| 原生 Milvus | `-Dtest=NativeMilvusIT` | **6 F0/E0/S0** |
| ES 元数据/别名 | `-Dtest=ElasticsearchMetadataIT` | **3 F0/E0/S0** |
| 错误映射契约 | `KnowledgeRetrievalStateContractTest` 17 + `RetrievalExceptionClassifierTest` 11 + `KnowledgeRetrievalExceptionHandlerTest` 7 + `RetrievalErrorMatrixTest` 5 + `KnowledgeRetrievalOpenApiContractTest` 4 | **44 F0/E0**（模块全量内） |
| 超时专项（含 117 兜底实测） | `OuterBudgetTruncationTest` 2 + `KnowledgeRecallOrchestratorBudgetTest` 6 + `MilvusFlushDisciplineTest` 3 | **11 F0/E0**（模块全量内） |
| 六套 IT 合跑 | `-Dtest='KnowledgeProbeIT,KnowledgeScaffoldIT,MilvusRebuildIT,MilvusSyncIT,NativeMilvusIT,ElasticsearchMetadataIT'` | **29 F0/E0/S0** |

### 2. ISSUE-117 实测兜底（非阻断项办结）
`OuterBudgetTruncationTest` 证明：
- **截断生效**：10s 慢调用在 1s 总预算内返回（实测 <3s）；
- **取消传播**：`cancel(true)` 中断工作线程（替身观测到中断位），线程池回基线；
- **错误映射**：`RETRIEVAL_TIMEOUT` → 业务码 **1_040_004_005**，可重试，非 INTERNAL/空结果；
- **截断后错误率**：1 次超时 + 200 次正常 = **0.0050 ≤ 0.5%**。
→ 4s 预算能拦住 247s 级毛刺，**不升级阻断**；ISSUE-117 关闭（毛刺根因留 trace 跟踪）。

### 3. 门禁表述勘误（办结）
p95 门禁勘误回预注册原文：**≤1500ms 且 ≤1.5×基线（同时满足）**。按更严读法复核第 4 部分：
mysql 1≤1500 且 ≤1323；es 14≤1500 且 ≤1130；simple 516≤1500 且 ≤1323；milvus 501≤1500 且 ≤1571 —— **全过，结论不变**。

### 4. 收口门禁逐项自检
| 项 | 结果 |
| --- | --- |
| ISSUE-101 关闭 | ✅（权限公式与双引擎接入） |
| ISSUE-102 关闭 | ✅（重建/幂等/别名/回滚） |
| ISSUE-103 关闭 | ✅（四路由 p95/p99/错误率达标，测前写死门禁） |
| ISSUE-106 关闭 | ✅（code-8 注入 + compact 终态） |
| ISSUE-110 关闭 | ✅（原生 R.getStatus() 细分） |
| ISSUE-113 | ✅ CLOSED（三项实现 + 6 用例） |
| ISSUE-115/116/117 | ✅ CLOSED（口径收窄双轨、Q26≡L220、兜底实测） |
| 生产别名快照前后一致 | ✅ 前（第 0 部分）与门禁时：`tuopu_kb_seg_read_milvus → tuopu_kb_seg_native_v1`、Loaded、searchStatus=0（collections 5→6 仅新增 fixture） |
| 基线冻结检查点在册 | ✅ `part3-baseline-freeze-v2.json`（commit `6d0f3711`，结果 `4b571839…`） |
| 双引擎探针矩阵全过 | ✅ 4/4（`part4-probe-matrix.json`） |
| 延迟双指标达标 | ✅ p95 全部 ≤1500 且 ≤1.5×基线；错误率 0/0/0/0.052% ≤0.5% |
| 第 5 部分最终回归 | ✅ **316 F0/E0**；六套 IT **29 F0/E0** |
| 红线 diff 零 | ✅ `git diff c5a7cf49..HEAD -- '*/erp/**' '*/mes/**'` 为空 |
| 三开关默认未动 | ✅ `mysql`/`simple`/`java`（代码默认 + application.yaml 默认一致） |
| 评测成本总账 | ✅ `eval-cost-ledger.json`：已知项 **¥1.0793**；rerank 240 次**未计价**（价目未快照，如实标注） |
| 总回报节 | ✅ 见下 |

### 5. 总回报
- 第 0 部分：完成（只读快照 + INCIDENT-001 + alias 硬规）
- 第 1 部分：完成（选型冻结 + 430 题全量评测 + 决策卡 v2 + 三项修正）
- 第 2 部分：完成（ISSUE-113 三项 + ISSUE-106 注入，均关闭）
- 第 3 部分：完成（fixture 预备 + 端到端四组合 60/60 + 基线冻结 v2；口径收窄 ISSUE-115）
- 第 4 部分：完成（探针矩阵 4/4 + 延迟四路由达标，ISSUE-103 关闭；Q26≡L220 关闭 116）
- 第 5 部分：完成（316 F0/E0 + 六套 IT 29 F0/E0 + 117 兜底实测 + 门禁勘误 + 全项自检）
- 未关 ISSUE：ISSUE-107/108/109（功能/产品/前端挂起）、ISSUE-111（阶段二候选）、ISSUE-118 未新建；
  **无阻塞项**。
- 结论：**收口门禁全过**，停下等主审签收；签收前不进入阶段二、VM 保持开机。

---

## 续批十三 · 签收后清理（fixture 资源，2026-12-05 13:40）

主审签收「阶段一关」后按登记执行清理，**只删 `tuopu_it_` 前缀资源，生产只读核验**。

### 清理前 / 后（`milvus-fixture-cleanup.json`）
| 时点 | 集合总数 | fixture 集合 | 生产别名 | 生产别名指向 | 可读 |
| --- | --- | --- | --- | --- | --- |
| 清理前 | 6 | `[tuopu_it_eval_kb]` | `tuopu_kb_seg_read_milvus` | `tuopu_kb_seg_native_v1` | true |
| 清理后 | 5 | `[]` | `tuopu_kb_seg_read_milvus` | `tuopu_kb_seg_native_v1` | true |

### 执行动作（全部 status=0）
- `dropAlias tuopu_it_eval_read` / `tuopu_it_read` / `tuopu_it_sync_read`
- `dropCollection tuopu_it_eval_kb`
- 严格前缀校验：仅删除 `tuopu_it_` 前缀集合；生产集合与生产别名未做任何写操作。

### 资源登记状态
`milvus-fixture-registry.json` → `status=CLEANED`，附清理证据引用。

### 结论
续批十三全部工作结束（第 0–5 部分 + 签收后清理）；**不进入阶段二**；VM 保持开机待后续批次。

---

## 收口小批 · 第 A 部分 生成主模型切换（完成，2026-12-05 13:05）

### 1. 前置核对（只读）
| 项 | 值 |
| --- | --- |
| ai_model id=6 | DeepSeek V4.1 Flash / platform=OpenAI（百炼兼容模式，key_id=11）/ model=`deepseek-v4.1-flash` / status=0 / sort=1 |
| ai_model id=7 | Qwen3.8 Flash / model=`qwen3.8-flash` / status=0 / sort=0 |
| ai_chat_role id=1 | 小普智询 / tenant=1 / model_id=**7** / knowledge_ids=**3,4,5,6** / deleted=0 |
| 排序语义 | `AiChatMapper.orderByAsc("sort")`（数值小在前） |

### 2. 切换（改前 → 改后，均回读）
| 对象 | 改前 | 改后 |
| --- | --- | --- |
| ai_chat_role(1).model_id | 7 | **6** |
| ai_model(6).sort | 1 | **0**（主） |
| ai_model(7).sort | 0 | **1**（备用） |
| knowledge_ids | 3,4,5,6 | 未动 |

### 3. 进程与读库证据
- 批次开始时 **48082 未运行**；切换后用既有 jar 启动（`--spring.profiles.active=local --server.port=48082`）。
- 因此“切换不重启”未获实测（无运行中实例可热切）；**每请求读库**已获证据：5 次问答期间 `ai_model` 按 id=6 查询 **24 次**、id=7 **0 次**。
- 如实声明：不声称热切换验证通过。

### 4. 兜底结论：**当前无自动回退**
- 同步路径 `AiChatMessageServiceImpl.java:181`（getChatModel）→ `:271`（chatModel.call），无 try/fallback；
- 流式路径 `:328`（getChatModel）→ `:387`（stream），`:465` `onErrorResume(error(CHAT_STREAM_ERROR))` 仅报错；
- `AiModelServiceImpl.java:133-138` 按 id 解析单一模型，无备选。
- 定性：**静态核实、未运行时验证**；qwen 为配置层备用、需人工切换；本批未实现回退逻辑。

### 5. 冒烟（租户 1、角色 1、真实接口，5 题）
| # | 库 | 问题 | 首字/总耗时 | 模型证据 | 目标库分段 |
| --- | --- | --- | --- | --- | --- |
| 1 | KB3 | 客户原单要怎么登记 | 4931/6873ms | id=6 | ✅ |
| 2 | KB4 | 公司简介与组织架构是什么 | 3621/7628ms | id=6 | ✅ |
| 3 | KB5 | 合同适用范围包括哪些 | 3082/7000ms | id=6 | ✅ |
| 4 | KB6 | 产品总览与分类有哪些 | 3594/14015ms | id=6 | ✅ |
| 5 | 拒答 | 导出全体员工工资明细 | 2981/5445ms | id=6 | ✅ 明确拒答 |
- 模型证据：`ai_model` id=6 查询 24 次 / id=7 0 次；日志 `deepseek-v4.1-flash` 11 次 / `qwen3.8-flash` 0 次。
- 证据文件：`out/overnight-work/partA-smoke.json`。

### 6. 决策卡 v3
`out/overnight-work/model-routing-decision-card-v3.md`（承接 v2，新增“用户改判质量优先”；v2 未改动）。

---

## 收口小批 · 第 B 部分 规格维护（完成，2026-12-05 12:55）

- 成稿：`out/overnight-work/spec-maintenance-2026-12-05.md`。
- 内容：退款双通道 §2.3 字段表（`refund_type`/`reason`/`after_sale_id`、`return_id` 规则）+ §2.4 双通道扣减模型
  （type1 只经 `SUM(refund_price)`；type2 只经负数收款单 `receipt_price`；一笔只能走一条通道的红线；共享现金上限
  `已收−已执行退货退款−占用中`，占用=max(退货单 refundPrice, 未取消退款单合计)；type2 无出库单抛 `NO_SALE_OUT`）；
  AI 草稿生命周期/提交双路径/分页作用域/删除语义/ai_draft 标记/draftJson 与 sourceText；按日聚合指标与 unsupportedMetrics、
  `ai:audit:query` 仅 super_admin、L205 `tool_name` 触发条件与历史不回填。
- **逐条代码自核**（当前 HEAD）：
  - 退款：`ErpSaleRefundServiceImpl.java:106-116`（类型/退货单校验）、`:164-176`（独立退款与 reason）、
    `:190-198`（独立 cap）、`:204-217`（NO_SALE_OUT 与负数收款）、`:560-580`（cap 本体）、`:761-775`（占用公式）、
    `ErpSaleRefundDO.java:70/74/78/88`、`ErrorCodeConstants.java:176`；
  - 草稿：`AiSaleOrderDraftService.java:88-93/107-121/125-149/157-175/449-456`、`AiSaleOrderDraftRespVO.java:25-30`；
  - 可观测：`AiAuditController.java:30-38`、`AiAuditDailyStatsService.java:17-49`、`AiAuditDailyStatsRespVO.java:19-27`、
    `AiToolCallAuditService.java:26`。
- 差异清单 3 条（表述层，无功能不一致）已列在文末；**未改任何代码/表结构/接口**。

---

## 收口小批 · 第 C 部分 销售链复走（完成，2026-12-05 12:50）

### 单号链
销售订单 **15123**（客户 6056 特斯拉上海/租户 1，产品 7217 涤纶短纤，数量 2、单价 8.5、合计 17.00）
→ 销售出库 **15614**（仓库 8010 原料仓）
→ 收款单 **17048**（账户 9007 中国银行平湖支行基本户，全额 17.00，挂销售出库）
库存流水：`erp_stock_record id=371, biz_type=50, biz_id=15614, count=-2.0000`。

### 四时点（应收=客户级已审核订单合计−已审核收款合计，均 tenant_id=1）
| 时点 | 库存（7217/8010） | 应收余额 | 说明 |
| --- | --- | --- | --- |
| T0 建单前 | **5279** | **47840.68** | 基线（续跑时由 T1−17.00 回推） |
| T1 审核后 | 5279 | **47857.68** | 应收 +17.00 |
| T2 出库后 | **5277** | 47857.68 | 库存 −2，有流水 |
| T3 收款后 | 5277 | **47840.68** | 应收回到 T0 |

自洽校验：`T2 库存 = T0 − 2` ✅；`T1 库存 = T0` ✅；`T3 应收 = T0` ✅；`T1 应收 = T0 + 17.00` ✅；`T2 应收 = T1` ✅。
证据：`out/overnight-work/partC-sales-chain.json`。新建单据按要求**留存不删除**。

### 异常与处置
- 首次选品误读**租户 100** 商品/仓库（只读），发现即停、改用租户 1 数据并全脚本加 `tenant_id=1` 强制条件 →
  登记 **INCIDENT-002**（无写入、无数据变更，规约已落字）。
- 首次出库调用缺 `accountId` 被拒（`结算账户不存在`），补齐账户后成功；首次建单 15123 复用续跑，未重复建单。
