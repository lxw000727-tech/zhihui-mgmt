# L195 独立批最终报告：AI 工具原生 SQL 租户隔离

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`（push `myhub snapshot:main`）
- 基线 HEAD：`e8263119`
- 执行日期：2026-12-02
- 硬约束：未改账号密码；未碰租户 100 数据（仅只读实测/对照查询）；未改红线方法体；未重启/操作 48082；本批以集成测试 + 临时只读探针完成，未启动 48083。

## 一、步骤 0：实测裁定（修复前）

探针：临时集成测试直接实例化 `ErpSaleOrderQueryToolFunction`，注入真实 MySQL JdbcTemplate，`ToolContext` 租户设为 **100**，请求 `limit=50`；仅 SELECT，无写操作。

修复前结果：

| 调用/对照 | 数值 |
| --- | --- |
| 工具（tenant=100） | total=**39**；摘要「已审核 15 张、未审核 24 张」 |
| 对照 SQL `erp_sale_order WHERE deleted=0` | **39** |
| 对照 SQL 加 `AND tenant_id=100` | **3** |

结论：**跨租户泄漏确认成立**。工具未带租户条件，tenant=100 时看到两租户合计 39 条（本租户 3 + 另一租户 36），而非仅本租户 3 条。

修复后复核（同一探针）：

| 调用/对照 | 数值 |
| --- | --- |
| 工具（tenant=100） | total=**3**（已审核 3） |
| 工具（tenant=1） | total=**36**（已审核 12、未审核 24） |
| 对照 SQL tenant100 / tenant1 | **3 / 36** |
| 缺失租户上下文 | 抛 `1040010002`「AI 工具缺少租户上下文，已拒绝执行」 |

## 二、步骤 1：核表

10 张涉及表全部存在 `tenant_id` 列，无缺列：

| 表 | tenant_id | 使用工具 |
| --- | --- | --- |
| erp_sale_order | ✅ | 销售订单 |
| erp_customer | ✅ | 销售订单（join） |
| erp_purchase_order | ✅ | 采购订单 |
| erp_supplier | ✅ | 采购订单（join） |
| erp_stock | ✅ | 库存 |
| erp_product | ✅ | 库存（join） |
| erp_warehouse | ✅ | 库存（join） |
| erp_product_unit | ✅ | 库存（join） |
| mes_pro_work_order | ✅ | 生产工单 |
| mes_qc_iqc | ✅ | IQC |

无“无 tenant_id 列”的表，无需主审裁定项。

## 三、步骤 2/3：5 处 SQL 改前 → 改后

统一租户来源：`ToolTenantUtils.requireTenantId(toolContext)`，取不到即抛 `TOOL_TENANT_CONTEXT_MISSING(1_040_010_002)`，不再默认 1。

1. 销售订单 `ErpSaleOrderQueryToolFunction.java:65`
   - 改前：`WHERE o.deleted = 0`；`LEFT JOIN erp_customer c ON c.id = o.customer_id`
   - 改后：`WHERE o.deleted = 0 AND o.tenant_id = ?`（args 首位 tenant）；`LEFT JOIN erp_customer c ON c.id = o.customer_id AND c.tenant_id = o.tenant_id`
2. 采购订单 `ErpPurchaseOrderQueryToolFunction.java:65`
   - 改前：`WHERE o.deleted = 0`；`LEFT JOIN erp_supplier s ON s.id = o.supplier_id`
   - 改后：`WHERE o.deleted = 0 AND o.tenant_id = ?`；`LEFT JOIN erp_supplier s ON s.id = o.supplier_id AND s.tenant_id = o.tenant_id`
3. 库存 `ErpStockQueryToolFunction.java:63`
   - 改前：`WHERE s.deleted = 0`；`p/w/u` join 无租户条件
   - 改后：`WHERE s.deleted = 0 AND s.tenant_id = ?`；`p.tenant_id = s.tenant_id`、`w.tenant_id = s.tenant_id`、`u.tenant_id = p.tenant_id`
4. 生产工单 `MesWorkOrderQueryToolFunction.java:65`
   - 改前：`WHERE deleted = 0`
   - 改后：`WHERE deleted = 0 AND tenant_id = ?`
5. IQC `MesIqcQueryToolFunction.java:60`
   - 改前：`WHERE deleted = 0`
   - 改后：`WHERE deleted = 0 AND tenant_id = ?`

聚合口径：销售 `GROUP BY o.status` 与库存 `SUM(s.count)` 均复用同一 `baseSql`，租户条件随 baseSql 进入；join 条件同时限定同租户，不存在“只过滤主表、明细表敞口”。

## 四、步骤 4：全 AI 模块同型扫描

| 文件 | 原生 SQL 用途 | 处理 |
| --- | --- | --- |
| `tool/function/AttendanceMyQueryToolFunction.java:67/83` | 本人考勤统计/明细 | 改为 `tenant_id = ?`，上下文缺失抛错 |
| `tool/function/UserProfileQueryToolFunction.java:75` | 用户资料工具 | 缺失上下文由“返回空”改为抛错（用户查询走 MyBatis，已由拦截器隔离） |
| `service/chat/AiUserCreateHandler.java:351/433/451/471/487` | 用户名唯一、部门/岗位下拉、名称→id | 5 处均补 `tenant_id = ?`，租户取 `TenantContextHolder.getRequiredTenantId()` |
| `service/chat/AiBizDataQueryService.java` | 审计 INSERT（L170 已修） | tenant_id 已取上下文；本批复核无写死 |
| 其余 `JdbcTemplate` | 均为只读查询/已在上面覆盖 | 无同型写操作遗漏 |

异步/线程池核查（只核不扩）：
- `AiChatMessageServiceImpl.java:718`：`CompletableFuture.runAsync` 外层显式 `TenantUtils.execute(tenantId, ...)`，租户已传递。
- `AiImageServiceImpl.java:109` `@Async executeDrawImage`、`AiKnowledgeSegmentService.java:74/120` 两个 `@Async`：**未显式捕获/传递租户上下文**，存在异步线程丢失租户的风险；本批按要求只报告，不扩大修改。
- 工具结果缓存：AI 模块未发现 `@Cacheable`/工具结果跨请求缓存，无跨租户缓存问题。

## 五、步骤 5：回归测试

新增 `ToolTenantIsolationTest`（5 条）：
- 租户 100 调销售工具：SQL 含 `o.tenant_id = ?`，参数首位 100；join 含 `c.tenant_id = o.tenant_id`。
- 租户 1 调工单工具：SQL 含 `tenant_id = ?`，参数首位 1。
- join 口径：销售/采购/库存三处 join 均带同租户条件。
- 聚合口径：销售 `GROUP BY` 与库存 `SUM` 均带租户参数。
- 缺失上下文：5 个工具全部抛 `TOOL_TENANT_CONTEXT_MISSING`。

结果对比：

| 套件 | 结果 |
| --- | --- |
| AI | **138 tests，F0/E0，Skipped 85**（基线 125；上一批 133 + 本批 5） |
| ERP | **183 tests，F0/E0**（不回退） |
| MES | **230 tests，F0/E0**（不回退） |

## 六、交付

- 改动文件：
  - `yudao-module-ai/.../enums/ErrorCodeConstants.java`（新增 1_040_010_002）
  - `yudao-module-ai/.../tool/function/ToolTenantUtils.java`（新增统一租户校验）
  - 5 个业务工具 + Attendance/UserProfile 工具
  - `AiUserCreateHandler.java`（5 处 raw SQL）
  - `ErpSaleOrderQueryToolFunctionTest.java`、新增 `ToolTenantIsolationTest.java`
- 标准 jar：`E:\xm\yudao-vue-pro\yudao-server\target\yudao-server.jar`396,053,237 字节，2026-12-02 21:17
- 报告与进度：`out/overnight-work/final-report-l195.md`、`out/overnight-work/progress-backend.md`
- 提交推送后新 HEAD 以 `git ls-remote myhub refs/heads/main` 为准。

## 七、遗留/已知风险

- 本批只解决“域内原生 SQL 的租户隔离”；部门数据权限（矩阵只管“能问哪个域”，域内仍全量）不在本批范围，维持已记录风险。
- `@Async` 图片/知识库任务租户上下文未显式传递，已报告，待主审另议。
- 修复前实测数字与主审预估（48/20）不同，是当前种子数据实际为 tenant1=36、tenant100=3；泄漏性质一致。