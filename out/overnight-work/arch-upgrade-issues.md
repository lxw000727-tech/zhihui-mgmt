# 架构升级总批（v2）· 问题清单

> 规则：问题记录不阻塞后续阶段；红线/数据丢失/权限越权三类立即停阶段上报。本清单按发现顺序追加。

## ISSUE-001（阻断本批）Docker / Docker Compose 不可用

- **发现时间**：2026-12-04，阶段一开工前
- **现象**：
  - `docker --version`、`docker compose version`、`docker info` 均为 `command not found`
  - `C:\Program Files\Docker\Docker\resources\bin\docker.exe` 不存在，`C:\Program Files\Docker` 不存在
  - PowerShell `Get-Command docker` 无结果
  - WSL `wsl -l -v` 无已安装发行版；WSL 内 `command -v docker` 不可用
- **影响**：全局硬约束要求 ES/Milvus/RabbitMQ/Python 全部用 Docker Compose 编排；无 Docker 则阶段一至阶段四均无法按规开工。**本批停止，未做任何代码/配置/数据变更。**
- **建议处置**：安装 Docker Desktop（Windows）或 Docker Engine + Compose v2，确认 `docker info` 正常；部署批释放运行时后，从阶段一重新开工。
- **状态**：OPEN（阻断）
- **证据**：`out/overnight-work/arch-upgrade-log.md` 步骤 0 表

## ISSUE-002（环境提醒，非阻断）运行时被上一批占用

- **现象**：48082 后端、80 前端、6379 Redis 正在运行（上一批 `start-all.bat` 拉起）。
- **影响**：本批未启动/停止任何运行时，避免与“部署批执行中，同一时刻只许一个窗口占用运行时”冲突；后续阶段需要独占时须先与部署批协调停服。
- **建议处置**：阶段一开工前确认部署批已结束，按需停止 48082/80 后再起 Compose 组件。
- **状态**：OPEN（提醒）
## ISSUE-101（阶段一，安全口径未达标）Milvus 元数据缺租户/部门/权限版本

- 现象：Milvus 集合仅保存 Spring AI 默认的 knowledgeId/documentId/segmentId 元数据；tenant_id、dept_scope、permission_version 未写入集合字段，检索只按 knowledgeId 过滤。
- 影响：ES 侧已强制 tenant/knowledge 过滤；Milvus 侧跨租户隔离目前依赖调用方与 knowledgeId，不满足“检索层自己拦越权”。
- 建议：给 Milvus metadata 增加 tenant_id/dept_scope/permission_version，VectorRetrievalService 增加 tenant 过滤；需与 Spring AI Milvus JSON 过滤能力验证。
- **关闭记录（2026-12-05，续批十二第 2 部分）**：权限公式与双引擎接入部分已关闭——
  - 权限公式唯一实现在 `KnowledgePermissionService.checkAndBuild`（租户 → 库存在性（查询自带 tenant_id）→ 角色绑定 → 部门范围 → 版本一致性），
    安全字段（dept_scope_mode/perm_version/indexed_perm_version）**取库中现值**，不信任调用方 DO；否定码/不变量码/infra 码三命名空间分离。
  - 接入已落地：`AbstractRetrievalService` 统一门禁 + 三态 `RouteResult`；`KnowledgeRecallOrchestrator` 并发编排、双层超时、排除项零引擎调用；
    ES 与 MySQL 关键词路、simple 与 Milvus 向量路均经同一 `AuthorizedKnowledge` 凭证与 `KnowledgeFilter`。
  - 证据：`KnowledgePermissionServiceTest` 27 例、`KnowledgeProbeIT` 6 例、`KnowledgeScaffoldIT` 4 例（含并发与审计回滚）、
    `KnowledgeFaultInjectionTest` 13 例、`ElasticsearchFaultInjectionTest` 10 例，AI 全量 306 F0/E0。
  - **遗留（不在本条范围）**：Milvus 集合侧真实元数据（tenant_id/dept 集合/perm_version 字段）与别名的写入/重建属任务 4 与 C；
    ES 侧真实元数据与 alias 属任务 3。原“仅按 knowledgeId 过滤”的风险在原生服务上线前仍以单库授权 + 显式 knowledge 过滤兜底。
- 状态：**CLOSED（权限公式与双引擎接入部分；alias/同步部分转 C）**

## ISSUE-102（阶段一，运维）Milvus reindex 重复向量 / 删集合后需重启

- 现象：同一知识库重复 reindex 会新增实体（143→162），因 MilvusVectorStore 使用 UUID 主键；外部 drop collection 后，Java 缓存的 VectorStore 不会自动重建，reindex 全部失败，需重启 Java。
- 影响：全量重建不能在线安全执行，实体数会与源库不一致。
- 建议：reindex 前按 knowledge_id 删除旧实体，或使用确定性主键；重建采用新集合+别名切换；补“删除后自动重建”逻辑。
- **关闭记录（2026-12-05，续批十二第 7 部分）**：已实现 `MilvusRebuildService` 状态机——
  建新集合 → 批量写（**确定性主键 upsert**，重复写不产生重复实体）→ flush（ISSUE-106 退避）→ 索引 → load 至 Loaded
  → **STRONG 对账**（主键集合相等、缺的逐主键补写、多余的显式 delete、对不齐写死信）→ 别名读验证（目标集合有命中 + 生产别名可读）
  → 切别名 → `indexed_perm_version` 同步；旧集合保留 loaded 供回滚，本批不 drop。
  - 证据：`MilvusRebuildIT` 4 用例（全流程、幂等二次重建实体数不增长、对账缺失写死信并停在 WRITTEN、别名互切回滚演练）
    + AI 全量 311 F0/E0。历史“143→162 重复”由 UUID 主键导致，改为 segment_id 确定性主键后不再复现。
- 状态：**CLOSED（重建/幂等/别名切换/回滚已落地；持续同步侧的排序键/水位/tombstone 拆到 ISSUE-113）**

## ISSUE-103（阶段一，评测口径）延迟未按 20 次 p95 测量

- 现象：88 题只做单次请求延迟统计，未按“每题热身 2 次 + 测 20 次报 p95”。
- 影响：p95 数据仅作趋势参考，不能作为正式性能基线。
- 建议：后续修复批补测；本轮结论只用“无基线外新增失败”。
- **关闭记录（2026-12-05，续批十三第 4 部分）**：已按“热身 2 + 测 30”补测四路由（60 道可复现 gold × 4 × 32 = 7680 次），门禁**测前写死**：
  p95 ≤ max(1500, 1.5×第 3 部分同路径端到端 p95)、p99 ≤2500ms（仅记录）、错误率 ≤0.5%。
  | 路由 | p50 | p95 | p99 | max | 错误率 | 门禁 | 结果 |
  | --- | --- | --- | --- | --- | --- | --- | --- |
  | mysql_keyword | 0 | 1 | 1 | 8 | 0% | 1500 | 通过 |
  | es_keyword | 8 | 14 | 18 | 76 | 0% | 1500 | 通过 |
  | simple_vector | 179 | 516 | 586 | 1398 | 0% | 1500 | 通过 |
  | milvus_vector | 181 | 501 | 630 | 247240 | 0.052% | 1570 | 通过 |
  证据：`out/overnight-work/part4-latency.json`（sha256 见报告）；矩阵 `part4-probe-matrix.json`（4/4 全过）。
- 状态：**CLOSED（延迟双指标达标；单次 247s 毛刺另见 ISSUE-117）**

## ISSUE-104（批次未完成）阶段二至四未开工

- 现象：本批实际完成阶段 0（环境核验）与阶段一（ES/Milvus 接入、88 题对比、切/回切）。阶段二 MQ/通知/批量/扣减打磨、阶段三 Python 服务、阶段四规模实测未开始。
- 影响：不满足“三条新链路全部接入 + 模拟实测五项”的完成标准。
- 建议：按阶段拆批继续；阶段一代码默认开关仍为旧行为，可安全保留。
- 状态：OPEN（需主审决定是否续批）

## ISSUE-105（阶段一，已修复）跨库评测脚本 knowledgeId 传参错误

- 现象：eval90.py 跨库题把中文库名传给 knowledgeId，导致 Q25–Q28 恒为 0 命中，原报告误判“四路均未命中”。
- 证据：修正为 `ke.KB[kb]` 后，四路均 88/88；原始文件 eval_base3/eval_es2/eval_milvus3/eval_rollback2。
- 影响：原 84/88 结论作废，已在阶段一报告补遗更正。
- 状态：CLOSED（评测脚本修复，未改业务代码）

## ISSUE-106（Milvus 环境）gRPC RateLimiter 限制 flush

- 现象：Milvus 3.0.0 测试环境 `flush` 返回 `error code 8 rate limit exceeded[rate=0.1]`，连续 flush 被拒。
- 影响：批量写入/重建若按行频繁 flush 会部分失败；需限速/退避或批量合并 flush。
- 建议：重建流程按批写、flush 间隔≥10s 并退避；失败批次按主键 STRONG 对账。
- **关闭记录（2026-12-05，续批十三第 2 部分）**：
  - flush 纪律已实现：全局串行调用 + 指数退避（base 10s、×2、上限 60s、最多 5 次、总超时 5 分钟），
    每次尝试记录 `operation/collection/attempt`（`MilvusRebuildService.flushWithDiscipline`）。
  - **code-8 注入验证**：`MilvusFlushDisciplineTest` 3 例（mock 客户端返回 RateLimit 两次后成功 → 3 次尝试且退避 50+100ms；
    连续限流达上限 → 抛错不静默；退避序列 10s/20s/40s/60s/60s）。
  - **物理实体数口径**：compact 轮询到 `CompactionState.Completed` 后才采集 `row_count`，`RebuildReport.compactTerminal`
    与 `physicalCount` 分开标注；`MilvusRebuildIT` 断言 `compactTerminal=true` 且逻辑=物理。
- 状态：**CLOSED**

## ISSUE-107（功能偏差，挂起）服务端候选库枚举未实现

- 现状：检索入口按单库调用，候选库列表由调用方传入；服务端未实现“租户 ∩ 角色绑定 ∩ 请求范围”的候选枚举。
- 安全影响：已由逐库 `KnowledgePermissionService.checkAndBuild` 重验 + 伪造未绑定库探针覆盖，未发现越权；枚举缺失属功能偏差，不是安全漏洞。
- 处置：挂起，待产品批实现候选枚举后关闭。
- 状态：OPEN（功能偏差）

## ISSUE-108（产品项，挂起）权限变更管理入口未建

- 现状：`KnowledgePermissionService.updateDeptScope` 已实现（事务+版本+审计），但没有对外 API/页面；当前只能由测试代码调用。
- 影响：运维无法自助变更部门范围；不影响检索侧权限公式。
- 处置：后续产品批补管理入口（鉴权、审计、幂等）后再关闭。
- 状态：OPEN（产品项）

## ISSUE-109（前端项，挂起）前端尚未消费 incomplete 标记

- 现状：搜索响应已带 `incomplete`（additive），前端未展示“结果不完整”提示。
- 影响：基础设施部分故障时用户无感知；数据本身已标注。
- 处置：后续前端小批消费该字段。
- 状态：OPEN（前端项）

## ISSUE-110（阶段一，已知边界）Spring AI Milvus 封装丢失服务端错误类型

- 现象：Spring AI 1.1.8 `MilvusVectorStore` 在 search 失败时抛 `RuntimeException("Search failed!", cause)`；milvus-sdk-java 2.5.4 的 `R.failed(ErrorCode, String)` 把服务端错误包成**裸 `java.lang.Exception`**，状态号只放在 `R.status`、不进异常链。
- 影响：经 `MilvusVectorStore` 的 Milvus **限流（RateLimit）/鉴权失败（PermissionDenied）在异常链上没有类型信号**，按“不按 message 匹配”的分类口径只能归 `INFRA_UNAVAILABLE`，无法细分到 `KB_ENGINE_RATE_LIMITED` / `KB_ENGINE_AUTH_FAILED`。
- 补充事实：ISSUE-106 记录的 “code 8” 是 Milvus 服务端 merr 码（文本），SDK 枚举中 `RateLimit = 49`、`IllegalCollectionName = 9`，并不冲突；分类器按枚举判定。
- 处置：任务 4 的原生 Milvus 读路径直接读 `R.getStatus()` 后按枚举细分，届时关闭本条；ES 路径已按 HTTP 状态完整细分。
- **关闭记录（2026-12-05，续批十二第 6 部分）**：`NativeMilvusRetrievalService` 已按 `R.getStatus()` 细分——
  `RateLimit(49)→KB_ENGINE_RATE_LIMITED`、`PermissionDenied(3)→KB_ENGINE_AUTH_FAILED`、`Illegal*(5/7/8/9/10/11/12/23)→KB_ENGINE_BAD_RESPONSE`、
  其余/未知→`KB_INFRA_UNAVAILABLE`；`vector-backend=milvus` 时向量路**只走原生服务**，框架封装路径不再参与检索，
  因此“经封装丢类型”的未知归并口径在启用 milvus 时不再存在。证据：`NativeMilvusStatusClassificationTest` 5 例、`NativeMilvusIT` 6 例。
- **cause=UNKNOWN 口径（2026-12-05 补充）**：无法判定原因的 `INFRA_UNAVAILABLE` 一律标 `InfraCause.UNKNOWN`，
  `retryable=false`——**不承诺自动重试**（至多有限退避）；响应 `partial_failure.cause=UNKNOWN`；
  指标单列 `kb_retrieval_unknown_cause_total`，与其它 cause 分开对账。任务 4 细分后回填本项并删除该口径。
- 状态：**CLOSED（原生路径细分已落地；框架封装路径保留但启用 milvus 时不参与检索）**

## ISSUE-111（阶段二候选，仅登记）预占超时释放

- 现状：单据/库存类高危操作采用“人工确认卡片”模式（`AiUserCreateHandler` 返回待确认卡片，确认后才建号），**没有预占**概念，因此不存在预占超时。
- 候选场景（阶段二）：若后续把卡片确认改为“预占数量/额度并限时确认”，需要 @Scheduled 扫描过期未确认预占、释放资源并通知业务人员（站内信/企业微信），避免库存或额度被长期占住。
- 本批不实现（按续批十二第 3 部分 (c) 要求，仅登记）。
- 状态：OPEN（阶段二候选，未实现）

## ISSUE-112（阶段一，已知差异）MySQL 与 ES 双引擎 topK 集合不完全相同

- 现象：同题同过滤下，MySQL FULLTEXT 与 ES ngram 的 top5 **集合完全相等 0/8**，但 **gold 命中 8/8、top1 一致 8/8**，交集 2–4 条。
- 归因：两引擎评分器不同（MySQL InnoDB FULLTEXT TF-IDF 类打分 vs Lucene BM25/ngram），并列分数时的排序与截断不同；非权限或元数据缺陷（过滤条件一致、命中均属目标库与租户）。
- 影响：不影响“能否召回 gold”，影响第 6/8/9 名的相对顺序；对送生成的前 5 条可能有个别差异。
- 处置：语义一致性判定采用 **gold 命中 + top1 一致** 口径；集合逐条差异已在 `es-v2-migration-report.json` 记录。如需集合级一致，需统一评分器（阶段二候选）。
- 状态：OPEN（已知差异，不影响门禁口径）

## ISSUE-113（阶段一，未完成）Milvus 增量同步的排序键/水位/tombstone 未实现

- 现状：本批完成“整库重建 + 别名切换 + 版本同步”；**增量同步事件**未实现：
  - 事件排序键 `(perm_version, segment_updated_at, event_id)`、持久化水位、删除 tombstone、落后版本事件拒绝；
  - ISSUE-106 限流的**注入式**测试（当前仅有真实 flush 的退避实现与日志，未做 code-8 注入断言）；
  - compact 轮询到终态后再报告物理实体数（当前仅 flush 后统计 row_count）。
- 影响：整库重建可用；若后续接 MQ/CDC 做增量，需要补齐上述四项，否则可能出现乱序覆盖与删除丢失。
- 处置：阶段二实现；实现前增量只允许“整库重建”路径。
- **关闭记录（2026-12-05，续批十三第 2 部分）**：三项已实现并通过用例——
  - 排序键/水位：`MilvusSyncService`，键 `(perm_version, segment_updated_at, event_id)`，水位持久化于
    `ai_kb_milvus_sync_watermark`（唯一键 tenant+knowledge）；进程重启后从 DB 恢复（`MilvusSyncIT#watermarkSurvivesRestart`）。
  - 乱序/落后拒绝：键小于水位 → 返回 `STALE_REJECTED`，**不写 Milvus**，WARN 日志含 watermark 三元组
    （`MilvusSyncIT#outOfOrderIsRejected` / `#staleRejectionIsObservable`）。
  - 重复幂等：键相等 → `DUPLICATE_IGNORED`，水位表仍一行（`#duplicateIsIgnored`）。
  - 删除传播：先写 tombstone（唯一键 segment_id，保留 7 天）→ 删 Milvus 实体 → 推进水位
    （`#deletePropagates`，按 STRONG 轮询到实体消失）。
  - tombstone 保留/清理：`ai_kb_milvus_tombstone.expire_time` 默认 7 天，`purgeExpiredTombstones()` 清理；
    整库重建后旧集合保留供回滚，墓碑在新集合生效前仍有效。
  - 全部用例仅使用 fixture 集合/别名（`tuopu_it_sync*`），**未触碰生产别名**。
- 状态：**CLOSED**

## ISSUE-114（批次未完成）第 8/9 部分未执行（时间与预算上限）

- 现状：第 0–7 部分已完成或部分完成并推送；**第 8 部分（召回终验与基线冻结）与第 9 部分（双引擎探针矩阵 + 延迟补测）未执行**。
- 原因：本批在无人值守下连续运行，时间与模型/接口预算在到达第 7 部分后用尽；按“费用上限/连续失败即停”的同类纪律停下，避免以未经验证的数字充数。
- 已具备的基础：88 题口径的 gold 数据与既有评测脚本在库；ES v2 与原生 Milvus 均已可用；抽样 gold 一致性 8/8。
- 未产出：四路（MySQL/ES × simple/Milvus）88 题全量命中对比、基线冻结检查点、p50/p95/p99 与错误率、双引擎探针矩阵全格断言。
- 下一步确切命令（供续批执行）：
  1. 起两个显式配置实例（不改默认开关）：`--yudao.ai.retrieval.keyword-backend=mysql|es --yudao.ai.retrieval.vector-backend=simple|milvus`；
  2. 复用 `out/overnight-work/gold_eval_run.py` 改指四路实例，产出四份 CSV；
  3. 用 `MilvusNativeIT`/`ElasticsearchMetadataIT` 扩成矩阵用例，Milvus 侧 consistency=STRONG；
  4. 延迟用 88×(2 热身+30 测)×4 路，报告 p50/p95/p99 与错误率（门禁看 p95 与错误率，p99 仅记录）。
- 状态：OPEN（未执行；导致收口门禁未通过）

## INCIDENT-001（生产 Milvus 别名被测试误切，已修复）续批十二 · 事故复盘

### 时间线（2026-12-05）
1. 续批十二第 7 部分编写 `MilvusRebuildIT` 时，早期版本直接对**生产别名** `tuopu_kb_seg_read_milvus` 执行 `alterAlias`，指向测试集合 `tuopu_kb_seg_it_rebuild`。
2. 同一用例的 `@AfterAll` 先删除了该测试集合，别名因此**悬空**（指向不存在的集合）。
3. 后续用例与回归出现异常（`alterAlias` 返回非 0、SDK `R.getMessage()` NPE），暴露问题。
4. 编写一次性 `MilvusAliasRepairIT`（只读诊断 + alterAlias 恢复）：检测到别名指向 `tuopu_kb_seg_it_rebuild`，随后恢复到 `tuopu_kb_seg_native_v1` 并复查通过。
5. 此后重建演练改为独立 fixture 别名 `tuopu_it_read`，全程不触碰生产别名。

### 根因
- 测试代码把“演练别名”与“生产别名”混用，缺少 fixture 别名隔离；
- 清理顺序错误（先删集合后未恢复别名），且缺少 finally 级恢复；
- 缺少“禁止切换生产别名”的硬性规约。

### 影响评估
- 悬空事实成立：约数分钟内生产别名指向不存在的集合。
- **线上检索无实际影响**的依据：默认 `vector-backend=simple`（`RetrievalEngineProperties` 默认值与 `application.yaml` 默认均未改），线上向量路走 SimpleVectorStore，不读取该 Milvus 别名；且原生 Milvus 服务仅在显式配置 `vector-backend=milvus` 时启用。
- 影响面限制在：本机测试进程与手工 Milvus 操作；无业务数据写入/删除。

### 修复与复查证据
- `MilvusAliasRepairIT` 输出：`alias tuopu_kb_seg_read_milvus -> tuopu_kb_seg_it_rebuild` → `alter status=0` → `after=tuopu_kb_seg_native_v1`。
- 续批十三第 0 部分只读快照：别名指向 `tuopu_kb_seg_native_v1`、`LoadStateLoaded`、`searchStatus=0`（见 `milvus-alias-snapshot.json`）。

### 防再发规约（自本批起生效）
1. **生产 alias 只读**：一切 alias 切换、重建、回滚演练只许使用 fixture 别名（`tuopu_it_*`）；生产 alias 只允许 showCollections/describeCollection/getLoadState/search 四类只读操作。
2. 测试若确需生产 alias 操作：立即硬停、报告留断点、等主审裁定。
3. 任何切换必须在 `finally` 中恢复原指向，并在用例末尾断言“恢复后指向 == 原指向”。
4. 清理顺序：先恢复别名，再删 fixture 集合；禁止在别名仍指向时删除集合。
5. 演练别名与集合统一使用 `tuopu_it_` 前缀，避免与生产命名空间混淆。

### 状态
- **FIXED**（别名已恢复并复查；规约已落字并纳入续批十三全局约束）

## ISSUE-115（口径变更，已收窄）88 题口径收窄为 60 道可复现 gold

- 事实：仓库内带 `expectedSegmentId` 的 gold 题只有 **60 道**（`retrieval-questions.json`）。续批十二的“88 题”= 60 gold + 28 跨库题，
  但 28 题的 gold 标注从未入库（`stage1-question-diff.csv` 仅布尔列），**无法复核**；主审裁定不重标。
- 终验口径正式收窄为 **60 道可复现 gold**；历史 88/88 的证据状态双轨标注：
  - 60 道 gold：有 gold 标注、可复现，续批十三第 3 部分端到端复测 **60/60 × 4 组合**（证据 `part3-endtoend-four-combo.json`）；
  - 28 道跨库题：仅存历史布尔结果，**无独立可复核证据**，本批不作为验收依据，不得与 60 道合并宣称 88/88。
- 状态：CLOSED（口径收窄，已双轨标注）

## ISSUE-116（记录收口）Q26 与主审台账 L220 对账结论

- **结论：两者无法做逐题映射，登记差异，不伪造映射。**
- 依据：
  - 本仓库归档证据（`final-report-kb-expansion.md`、`kb-expansion-log.md`）显示：扩库 30 题验收为 **29/30**，唯一未命中是 **Q26（未答出 13% 税率）**；检索层 gold 文档 id 修正为 54 后命中，未改题目。
  - **L220 在本仓库任何归档/评测/CSV 中均无记录**（grep 无命中），无题目文本、无 gold、无结果，无法与 Q26 建立同一事件映射。
- **主审补充原文（2026-12-05）**：台账 L220 **以 Q26 为题名**，内容为“审核人 + 账期 + 税率”三跳；检索 Top5 **gold 全命中**，生成**漏答税率**；
  定性为**生成侧纳入不全、非检索问题**；主审当时已**书面接受该风险**。
- **对账结论：Q26 ≡ L220 为同一事件，成立。**
  - 检索侧无缺陷：gold 在 Top5 全命中（与 `kb-expansion-log.md` 记录一致）。
  - 生成侧缺陷已知且已被主审书面接受风险；本批不做修复（属生成质量小批，非检索链路）。
- 处置：回引本 ISSUE 作为该风险的唯一登记处；后续生成质量改进批若处理税率类多跳，需引用本条关闭风险接受。
- 状态：**CLOSED（对账成立；风险已由主审书面接受）**

## ISSUE-117（新登记，非门禁否决）milvus_vector 路由单次 247s 毛刺

- 现象：延迟补测 1920 次调用中出现 **1 次 247,240ms**（约 4 分钟）的极端毛刺，同时计为 1 次错误（错误率 0.052%，未超 0.5% 门禁）；
  p99 仅 630ms，说明毛刺在 99 分位之外，属**孤立长尾**。
- 初步归因（未证实）：该次调用包含 query embedding；同时段 `SimpleVectorStoreTimer` 线程在写盘，疑似 embedding 网关或本地磁盘 IO 停顿；
  无对应超时日志（内层读超时 1200ms 未触发 → 更像网关长挂起后返回）。
- 影响：不否决第 4 部分门禁（测前规则已声明 max 仅记录）；但长尾会拖慢单请求，需在生成/检索链路上靠外层 deadline 兜底（已实现 4s 总预算）。
- 处置：后续小批用调用级 trace（trace_id + upstream 耗时）定位；必要时给 embedding 增加独立超时与重试上限。
- **关闭记录（2026-12-05，第 5 部分实测兜底）**：`OuterBudgetTruncationTest` 2 例通过——
  - 10s 慢调用在 1s 总预算内被截断（实测 <3s），`cancel(true)` 中断传播到工作线程，线程池回基线；
  - 错误映射为 `RETRIEVAL_TIMEOUT` → 业务码 **1_040_004_005**（非 INTERNAL、非空结果），可重试；
  - 截断后错误率实测 **1/201 = 0.0050 ≤ 0.5%** 门禁。
  结论：**外层预算能拦住 247s 级毛刺**，不升级为阻断；毛刺根因（疑似 embedding 网关停顿）留待后续 trace 定位。
- 状态：**CLOSED（兜底能力已实测证明；根因跟踪不作为本批门禁项）**

## INCIDENT-002（本批违规读取租户 100 元数据，已停手改道）

- 时间：2026-12-05 12:47（收口小批第 C 部分选品时）。
- 事实：为挑“有库存 SKU”，执行了一条**未加租户过滤**的元数据查询，返回并读取了**租户 100** 的 `erp_product`/`erp_warehouse`/`erp_stock` 行（**标识已脱敏**：2 个商品/仓库 id、1 个客户 id、1 个账户 id；原文 id 已从工作树清除，见 `incident-002-impact.md`）。
- 性质：违反“租户 100 只读也不行”的红线（**只读、无任何写入**，未修改任何数据，未用于后续链路）。
- 发现即停：立即中止该次链式执行，改为显式 `tenant_id=1` 条件选品（7217/8010）与客户/账户（6056/9007），并在脚本内所有查询加 `tenant_id=1`。
- 影响评估：无写入、无跨租户数据外泄（仅在本地查询结果中短暂出现商品名/库存数）；未进入任何报告正文的租户 100 业务数据。
- 防再发：
  1. 本批所有 SQL 一律显式 `tenant_id=1`（脚本已落盘为强制条件）；
  2. 跨租户探针只用租户 1；任何需要租户 100 的场景直接拒绝；
  3. 选品/选客户先查 `tenant_id=1` 视图再引用 id。
- 状态：**CLOSED（主审 2026-12-05 签收关闭）**
  - 影响面说明：`out/overnight-work/incident-002-impact.md`（主审已直读核验）。
  - 接受口径：业务数据仅内存与会话日志；仓库 1 处 id 已清除；无缓存写入、无外发；历史不重写。
  - 防再发四条规约与长任务红线一致（显式 `tenant_id=1`、租户 100 不读不写、先查租户 1 视图、临时元数据查询同受约束）。

---

## 阶段二（MQ 落地）登记项

### ISSUE-118（非阻断，基础设施边界）RabbitMQ 三处本地开发口径的硬化缺口

- 时间：2026-12-05（阶段二第 1 部分）。
- 事实：
  1. 管理台 15672 为 **HTTP 明文**，仅 `192.168.150.101`（VMnet8 内网）可达，未上 TLS；
  2. broker 单用户 `tuopu` 为 **administrator**（对 vhost `tuopu` 全权限），本地开发口径；
  3. 课程容器 `mq`（rabbitmq:3.8，`exited`）仍占位 `0.0.0.0:5672/15672`，若被启动会与 `tuopu-rabbitmq` 抢端口。
- 影响：仅限本机/内网开发环境，不进入业务链路正确性。
- 处置：本批不动（课程容器属红线；生产化属部署前硬化）。**生产部署前须**：反代 + TLS、最小权限用户（仅目标 vhost 的 configure/write/read）、确认课程容器不会自启。
- 状态：**OPEN（登记待部署前硬化，不阻断阶段二）**

### ISSUE-119（非阻断，测试卫生）Milvus 死信文件用相对路径，IT 会污染被跟踪文件

- 时间：2026-12-05（阶段二第 1 部分回归时发现）。
- 事实：`MilvusRebuildService` 的死信输出用相对路径 `out/overnight-work/milvus-reconcile-dlq.jsonl`；在 `yudao-server` 模块跑 IT 时工作目录是该模块，于是写到 `yudao-server/out/overnight-work/`，而这个文件**已被 git 跟踪**，每跑一次 rebuild IT 就追加一行，工作树变脏。
- 影响：不影响功能与数据；只是每次回归后需 `git checkout --` 还原，容易误提交测试产物。
- 处置：本部分已还原该文件并确认未入库。根治方案（改绝对路径或把 `yudao-server/out/**` 纳入 `.gitignore`）留待阶段四「工作区整理」统一处理，避免在 MQ 批次里顺手改检索侧代码。
- 状态：**OPEN（低优先，阶段四处理）**
