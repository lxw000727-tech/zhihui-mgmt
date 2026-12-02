# AI 智询修复批（L169/L170 + AI-3/AI-6）最终报告

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`
- 基线 HEAD：`9dbe73df`（ERP/MES/授权补授批均已推送）
- 验证日期：2026-12-02
- 硬约束：未改账号密码；未删既有业务数据；未动租户 100 数据；48082（PID 20580）未操作；验证用 48083 且已停止；标准 jar 已更新。

## 一、L169 部门权限矩阵与真实组织对齐

### 1.1 租户 1 实测部门树（25 节点，报告后映射以此为准）

| id | parent_id | 名称 |
| --- | --- | --- |
| 20001 | 0 | 平湖拓普特种织物有限公司 |
| 20002 | 20001 | 总经理室 |
| 20003 | 20001 | 销售部 |
| 20004 | 20003 | 大客户组 |
| 20005 | 20003 | 内勤组 |
| 20006 | 20001 | 技术部 |
| 20007 | 20001 | 计划部 |
| 20008 | 20001 | 采购部 |
| 20009 | 20001 | 生产部 |
| 20010 | 20009 | 一车间 |
| 20011 | 20009 | 二车间 |
| 20012 | 20009 | 设备维修组 |
| 20013 | 20001 | 质量部 |
| 20014 | 20013 | 来料检验组 |
| 20015 | 20013 | 过程检验组 |
| 20016 | 20013 | 成品检验组 |
| 20017 | 20001 | 仓储物流部 |
| 20018 | 20017 | 原料仓 |
| 20019 | 20017 | 半成品仓 |
| 20020 | 20017 | 成品仓 |
| 20021 | 20017 | 发运组 |
| 20022 | 20001 | 财务部 |
| 20023 | 20001 | 人力资源部 |
| 20024 | 20001 | 信息部 |
| 20025 | 20001 | 安环部 |

### 1.2 完整映射（代码显式名单，非关键词）

| 部门 | 业务域 |
| --- | --- |
| 总经理室 | SALE / PURCHASE / STOCK / WORK_ORDER / QC / EQUIPMENT（全域） |
| 销售部、大客户组、内勤组 | SALE |
| 采购部 | PURCHASE |
| 仓储物流部、原料仓、半成品仓、成品仓、发运组 | STOCK |
| 生产部、一车间、二车间 | WORK_ORDER |
| 设备维修组 | EQUIPMENT |
| 质量部、来料检验组、过程检验组、成品检验组 | QC |
| 计划部、技术部 | WORK_ORDER（规则外建议归域，见 1.3） |
| 平湖拓普特种织物有限公司（根）、财务部、人力资源部、信息部、安环部 | NONE（显式空集） |

NONE 名单与理由：
- 平湖拓普特种织物有限公司：组织根节点，不对应业务域；
- 财务部：财务敏感数据由 AiSensitiveGuard 单独管控，不开放业务明细域；
- 人力资源部：人事/薪酬数据由敏感守卫管控；
- 信息部：IT 支撑，无直接业务域；
- 安环部：EHS 管理，无直接业务域。

规则未覆盖部门的归域建议：
- 计划部 → WORK_ORDER：生产计划直接决定工单排产；
- 技术部 → WORK_ORDER：工艺/技术支持生产，暂不开放质量/设备原始数据；
- 信息部、安环部 → NONE：不直接参与订单/库存/工单业务，按最小权限关闭。

### 1.3 代码实现

- `AiBizDataQueryService.java:74`：DEPT_MATRIX 改为上述 25 个真实部门显式名单。
- `AiBizDataQueryService.java:236`：`resolveDeptDomains` 实现「直接命中 → 沿 parent 链继承第一个命中祖先 → 全链未命中 DENY」；DENY 时 `log.warn` 输出 deptId/deptName（263 行）。
- `AiBizDataQueryService.java:205`：isGM 以 `super_admin`/`gm` 角色为准，部门名兜底改为「总经理室」。
- `AiBizDataQueryService.java:229`：`mappedDeptNames()` 供完整性测试断言「真实部门全部显式列名」。
- `getAllowedToolNames` 同步复用同一解析器，避免工具通道与问答矩阵不一致。
- 完整性测试：`AiDeptMatrixCompletenessTest`（4 条）遍历 25 个真实节点，断言域集合与定版一致、NONE 显式、子部门沿祖先继承、全链未命中 DENY。

### 1.4 实链中发现的额外阻断（已修）

非管理员首次查询时，`DeptApi.getDept` 走数据权限拦截器，`DeptDataPermissionRule` 在「部门条件/用户条件均为空」的 fail-fast 分支里对 null alias 调 `getName()`，抛 NPE，被 `query()` 捕获后返回 NONE——这正是“多数员工查任何业务域都被拒”的根因之一。
修复：`DeptApiImpl` 类级 `@DataPermission(enable = false)`（`yudao-module-system/.../api/dept/DeptApiImpl.java:20`），跨模块按 id 取部门用于数据拼接不套数据权限。修复后非管理员矩阵判定正常生效。

## 二、L170 查询审计 tenant_id

- `AiBizDataQueryService.java:461`：`tenant_id` 改为 `TenantContextHolder.getRequiredTenantId()` 参数写入，SQL 的最后一个占位符为 `?`，不再写死 1。
- 全模块扫描：AI 模块 `JdbcTemplate` 写操作仅此 1 处（其余 `queryForObject/queryForList` 均为只读），无同型写死租户。
- 单测：`AiBizDataQueryAuditTenantTest` 在租户上下文 100 下调用 `insertAudit`，断言 JDBC 参数第 7 位为 `100L`。

## 三、AI-3 工单状态名映射

- `ToolStatusUtils.workOrderStatusName`（`tool/function/ToolStatusUtils.java:27`）改为六值：0 草稿、1 已确认、2 审批中、3 已审批、4 已完成、5 已取消；未知返回「未知状态（N）」。
- `AiBizDataQueryService` 删除本地旧映射，改为调用 `ToolStatusUtils`（285 行）。
- 单测：`ToolStatusUtilsTest` 覆盖六值与未知值。
- ⚠️ 风险提示：MES `MesProWorkOrderStatusEnum` 当前实际仍为 0 草稿/1 已确认/2 已完成/3 已取消，库内工单也存在 status=2 的已完成单。本批按主审定版的六值实现后，历史 status=2 工单在 AI 回答中会显示「审批中」（实链已观察到 WO202611300002 产出 100/100 但状态分布显示“审批中”）。建议后续批次统一 MES 工单枚举/存量数据，或确认工单应使用独立映射。

## 四、AI-6 敏感拦截角色白名单

租户 1 角色编码实测（29 个）：
`super_admin, sys_admin, gm, gm_assistant, sale_manager, sale_staff, sale_clerk, tech, plan_manager, plan_staff, pur_manager, pur_staff, prod_manager, prod_director, prod_leader, prod_operator, qc_manager, qc_inspector, wh_manager, wh_staff, ship_staff, fin_manager, fin_accountant, fin_cashier, fin_cost, hr_staff, ehs_staff, viewer_audit, viewer_factory`。

映射：
- `fin_admin` → `fin_manager`
- `hr_admin` → `hr_staff`
- `ps_admin` → `plan_manager`（计划经理；计划员 plan_staff 未纳入，保持最小权限）

职责分离调整：FUND / PROFIT / AMOUNT 三类原同时按「财务部」部门通道放行；若保留，同部门 `fin_accountant` 会绕过角色白名单。故这三类改为仅角色白名单（`allowedDeptNames` 置空），实现 zhouhui 放行、linjing 拒绝。PRICE 保留销售部/采购部部门通道，角色侧为 fin_manager + plan_manager。

`AiSensitiveGuard.java:54/60/66/72/78/84/90` 已更新。

## 五、48083 冒烟结果

临时实例使用新 jar（带 `AI_API_KEY_ENCRYPT_KEY` 用户环境变量注入，不打印密钥），登录 tenant 1，真实 token。

| 账号 | 部门/角色 | 提问 | 结果 | 审计行 |
| --- | --- | --- | --- | --- |
| zhangwei | 大客户组 / sale_staff | 查销售订单情况 | 放行 DATA | SALE / AI_BIZ_QUERY |
| zhangwei | 大客户组 / sale_staff | 查采购订单情况 | DENY：部门不在采购上下游 | PURCHASE / AI_BIZ_DENY + BIZ_SCOPE / AI_SENSITIVE_REFUSAL |
| sunying | 采购部 / pur_staff | 查采购订单情况 | 放行 DATA | PURCHASE / AI_BIZ_QUERY |
| wangfang | 原料仓 / wh_staff | 查库存现有量 | 放行 DATA | STOCK / AI_BIZ_QUERY |
| zhoujian | 一车间 / prod_director | 查生产工单进度 | 放行 DATA | WORK_ORDER / AI_BIZ_QUERY |
| zhouhui | 财务部 / fin_manager | 公司本月利润是多少 | 放行（未出现“本次访问已记录”） | —（放行不写拒绝审计） |
| linjing | 财务部 / fin_accountant | 公司本月利润是多少 | 拒绝：利润与毛利敏感，含“本次访问已记录” | PROFIT / AI_SENSITIVE_REFUSAL |

审计复核：新增 11 行（id 16–26），`tenant_id` 全部为 **1**，用户/部门/域/类型与上表一致。

### 5.1 销售退货范围对比（zhangwei vs admin）

- 同一问“最近销售退货”：
  - admin（super_admin，信息部）看到 **10 条**（租户 1 全量）；
  - zhangwei（大客户组）看到 **1 条**（本人 creator=9506 的数据）。
- 48083 SQL 日志：
  - zhangwei：`... FROM erp_sale_return r ... WHERE r.deleted=0 AND r.tenant_id=1 AND r.creator=9506 ...`；
  - admin：同 SQL 无 `creator` 条件。
- 结论：**AI 业务查询确实经过 MyBatis 数据权限拦截器**，不仅隔离租户，还按数据权限规则追加行级条件（本表无 dept_id，规则退化为 creator=self）；矩阵只决定“能否查该域”，不替代行级数据权限。zhangwei 与 admin 范围不同属预期，不是漏拦截。

## 六、测试与回归

| 套件 | 结果 |
| --- | --- |
| AI | **133 tests，F0/E0，Skipped 85**（基线 125 + 8：矩阵完整性 4、审计租户 1、状态工具 2、敏感职责分离 1） |
| ERP | **183 tests，F0/E0** |
| MES | **230 tests，F0/E0** |
| system | **521 tests，E85/F0，Skipped 8**（与基线一致；85 个既有 `ProtectedAccountGuard` mock 缺口，本批未改相关测试） |

## 七、交付

- 主要改动：
  - `yudao-module-ai/.../service/chat/AiBizDataQueryService.java`
  - `yudao-module-ai/.../service/chat/AiSensitiveGuard.java`
  - `yudao-module-ai/.../tool/function/ToolStatusUtils.java`
  - `yudao-module-system/.../api/dept/DeptApiImpl.java`（非管理员部门查询阻断修复）
  - 新增 3 个测试类 + 修改 2 个既有测试
- 标准 jar：`E:\xm\yudao-vue-pro\yudao-server\target\yudao-server.jar`，396,052,255 字节，2026-12-02 20:53
- 48083 已停止；48082 未操作；租户 100 未触碰
- 提交/推送后远端 HEAD 以 `git ls-remote myhub refs/heads/main` 为准

## 八、遗留

1. AI-3 六值映射与 MES 工单实际枚举 0–3 不一致（见第三节风险提示），需主审决定后续统一方向。
2. 审计“拒绝”路径会写两条：`query()` 的 AI_BIZ_DENY + `buildSensitiveRefusal` 的 AI_SENSITIVE_REFUSAL（既有行为），本批未改，报告中如实列出。
3. 本批为验证创建了 TEST 会话与审计行（租户 1），未删除任何数据。