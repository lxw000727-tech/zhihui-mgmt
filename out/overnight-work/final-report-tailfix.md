# 后端收尾补测批最终报告

- 开工/代码 HEAD：`d660a1a9`；本批代码 HEAD：`045ab13f`（报告提交后以 `git ls-remote myhub refs/heads/main` 为准）
- 验证实例：**48086**（已停止）；48082 未动；租户 1 实测；租户 100 未写。
- 基线：ERP 197 / AI 172 / MES 230 / system 533，F0/E0；system S8、AI S85 既有跳过不变。

## 步骤 0：测试计数对账

| 测试类 | 模块 | surefire 实际 | 说明 |
| --- | --- | --- | --- |
| HrPayrollServiceTest | system | 8 条执行 | 既有 5 + 本批新增 3（复活/拒绝/幂等） |
| SensitiveAmountSerializerTest | system | 2 条执行 | 本批新增 2 |
| ErpStockReconDispositionTest | ERP | 2 条执行 | 本批新增 2 |
| ToolDataScopeUtilsTest | AI | 3 条执行 | 本批新增 3 |

增量构成：system +5 = 薪酬新增 3 + 序列化新增 2；马拉松报告“HrPayrollServiceTest 8 条 + 序列化 10 条”是**类总条数**与“新增条数”混写，实际新增 3+2=5。ERP +2、AI +3 与报告吻合。无测试类因命名/路径未被执行；无需修配置。

## 步骤 1：对账处置独立权限

- 盘点：租户 1 持有 `erp:stock:query` 的角色：super_admin、gm、gm_assistant、plan_manager、plan_staff、wh_manager、fin_cost、viewer_audit、viewer_factory。
- 新增菜单 13556 `库存对账处置`，权限 `erp:stock-recon:dispose`，挂库存查询菜单 624 下；SQL `out/overnight-work/tailfix-recon-dispose-perm.sql`（幂等）。
- 授予：super_admin、gm、wh_manager、fin_manager（4 角色均存在）。
- 接口注解改为 `erp:stock-recon:dispose`。
- 实测（48086）：新造差异 id=4；plan_manager PUT 403、GET 仍 200；wh_manager PUT `code=0`；审计落库。
- 回滚：DELETE 该菜单及 role_menu（SQL 文件注释）。

## 步骤 2：售后索赔独立权限

- 新增菜单（挂销售订单 672）：
  - `erp:sale-after-sale:query` 13557
  - `erp:sale-after-sale:create` 13558
  - `erp:sale-after-sale:update` 13559
- 授予：
  - query：原持有 `erp:sale-order:query` 的 12 角色；
  - create/update：原持有 `erp:sale-order:update` 的 super_admin/sale_manager/sale_clerk，另补 sale_staff（验收要求 zhangwei 全链可走通；sale_staff 原本无 sale-order:update，若不补授无法满足验收，报告如实记录该扩展）。
- SQL `out/overnight-work/tailfix-after-sale-perm.sql` 幂等。
- 实测：zhangwei(9506) 对订单 15055 创建→处理中→关闭全部 `code=0`；pur_staff(9512) page 403；接口已改用新串，旧串不再放行（注解代码直读）。
- 兼容：原售后接口行为不变，仅权限串迁移。

## 步骤 3：阶段 2/3 掩码 live 补测

- 临时探针：角色 `mask_probe`（id 20130）、账号 `maskprobe`（id 9730，密码 123456，租户 1，部门 20024）；仅授薪酬查询、销售订单 query/export、采购订单 query/export。
- 矩阵实测：
  | 用例 | maskprobe | 对照 |
  | --- | --- | --- |
  | 薪酬列表 8 字段 | `baseSalary/grossSalary/netSalary` 均 `"***"` | hr_staff 9531 明文 |
  | 销售订单列表/详情 | `totalPrice/totalProductPrice/productPrice` 均 `"***"` | admin 明文 1200/100 |
  | 采购订单列表/详情 | `totalPrice/totalProductPrice/productPrice/taxPrice` 均 `"***"` | pur 白名单角色明文（有数据范围内） |
  | 导出 Excel | 价格字段为空（设计允许的“字段缺失”口径；Excel 不支持字符串 `"***"`） | admin 导出明文 |
  | 未授权模块 | `/erp/stock/page` → 403 | — |
- 清理：删除 maskprobe 用户、mask_probe 角色、role_menu/user_role；四表计数均 0；maskprobe 再登录返回“账号密码不正确”。已清 `menu_role_ids`/`permission_menu_ids` 缓存。
- 说明：阶段 2/3 掩码路径在正式角色中不可达（有查询权限的角色都在白名单），本次临时探针是主审授权构造；清理彻底。

## 步骤 4：AI 按日聚合接口

- `ai_query_audit` 实际列：id、user_id、username、dept_name、domain、audit_type、question、creator/create_time/updater/update_time/deleted/tenant_id。
- 无 tool_name、截断、迭代上限、配额拒绝字段；接口不编造：
  - 支持：date、totalCalls、distinctUsers、refusedCount（AI_BIZ_DENY + AI_SENSITIVE_REFUSAL）、auditTypeCounts；
  - 不支持：toolCounts、truncationCount、iterationLimitCount、quotaRejectedCount（返回空/unsupportedMetrics）。
- 接口：`GET /ai/audit/daily-stats?startDate=&endDate=`，跨度 ≤92 天，按当前租户聚合；权限 `ai:audit:query`（菜单 13560，仅 super_admin）。
- 实测：admin 2026-12-02/03 返回 37/21 次、6/3 用户、拒答 12/8；非超管 zhangwei 403。
- 单测：`AiAuditDailyStatsServiceTest` 3 条（聚合/空/跨度超限）。

## 步骤 5：回归

| 套件 | 开工基线 | 收尾 | 增量 |
| --- | --- | --- | --- |
| ERP | 197 | **197** F0/E0 | 0 |
| AI | 172 | **175** F0/E0/S85 | +3（审计聚合单测） |
| MES | 230 | **230** F0/E0 | 0 |
| system | 533 | **533** F0/E0/S8 | 0 |

## SQL/权限清单

- `out/overnight-work/tailfix-recon-dispose-perm.sql`
- `out/overnight-work/tailfix-after-sale-perm.sql`
- `out/overnight-work/tailfix-ai-audit-perm.sql`
- 备份：`out/overnight-work/backup-system-menu-tailfix-20261204.sql`

## 交付

- 标准 jar：`yudao-server/target/yudao-server.jar`，396,173,955 字节，SHA-256 `7bfef08ed57fb49db810e54b9ffb5c7af774e3156f13d8ed5b90b903ca39e934`
- 48086 已停止；48082 未重启；租户 100 未写。
- 跳过/未完成：无阶段跳过；导出掩码采用“字段缺失”口径（设计允许），如需 Excel 文本 `"***"` 需后续自定义 Excel converter。
