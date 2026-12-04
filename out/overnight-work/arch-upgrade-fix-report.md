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