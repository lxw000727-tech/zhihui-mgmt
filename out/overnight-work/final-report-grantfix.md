# 授权补授微批（grantfix）最终报告

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`
- 基线 HEAD：`a92b3c44`（MES 加固批已推送）
- 本批性质：**纯租户 1 授权数据增量**，无代码改动；新增 SQL 脚本 1 个
- 执行日期：2026-12-02
- 约束执行：只动租户 1；租户 100 零新增；未改任何账号密码；未删除既有授权；每项先查后补。

## 一、进度

1. 导出两菜单权限串与当前角色授予现状（见第二节）。
2. 发现 `mes:wm-return-vendor:finish` 在 `system_menu` **没有按钮行**（控制器 `@PreAuthorize` 使用该串，但库内只有 `update-status` 行），仅补 `role_menu` 无法生效；按最小必要新增该按钮菜单行后，再给 `wh_staff` 授权。
3. 按职责分离补授薪酬权限；补齐财务经理/出纳缺失的父级「人力资源」与薪酬页面行，保证菜单树可达。
4. 清理租户 1 的 `menu_role_ids` 与相关 `permission_menu_ids` 缓存（仅缓存，无业务数据）。
5. 用 wangfang / zhouhui / qianli / luodan 在租户 1 登录，读取 `get-permission-info` 做可见性矩阵复验。
6. 落 SQL 脚本与本报告，提交推送。

## 二、现状导出（补授前）

### 2.1 供应商退货菜单

页面行：`1224`（parent `13483` 退货与盘点，type=2，path=`return-vendor`）。

| 菜单 id | 名称 | 权限串 | 类型 |
| --- | --- | --- | --- |
| 1224 | 采购退货（页面） | — | 2 |
| 1225 | 供应商退货单查询 | `mes:wm-return-vendor:query` | 3 |
| 1226 | 供应商退货单新增 | `mes:wm-return-vendor:create` | 3 |
| 1227 | 供应商退货单修改 | `mes:wm-return-vendor:update` | 3 |
| 1228 | 供应商退货单删除 | `mes:wm-return-vendor:delete` | 3 |
| 1229 | 供应商退货单导出 | `mes:wm-return-vendor:export` | 3 |
| 1230 | 供应商退货单状态变更 | `mes:wm-return-vendor:update-status` | 3 |
| — | 完成退货 | `mes:wm-return-vendor:finish` | **库内缺失** |

补授前授予：
- `super_admin`：1224/1225/1226/1227/1228/1229/1230。
- `wh_staff`：1224（页面）、1225（query）、1226（create）、1227（update）；无 finish（菜单行本身不存在）。
- 其它业务角色：无。

### 2.2 薪酬菜单

页面行：`5140` 薪酬核算（parent `5100` 人力资源，type=2，path=`payroll`）。

| 菜单 id | 名称 | 权限串 | 类型 |
| --- | --- | --- | --- |
| 5140 | 薪酬核算（页面） | — | 2 |
| 5141 | 薪酬查询 | `system:hr-payroll:query` | 3 |
| 5142 | 薪酬编辑 | `system:hr-payroll:update` | 3 |
| 5143 | 薪酬生成 | `system:hr-payroll:create` | 3 |
| 5144 | 薪酬复核发放 | `system:hr-payroll:review` | 3 |
| 13486 | 薪酬发放 | `system:hr-payroll:pay` | 3 |

（库内无 payroll 的 delete/export 按钮行，符合定案“delete/export 不授业务角色”。）

补授前授予：
- `super_admin`：5100/5140/5141/5142/5143/5144/13486。
- `hr_staff`：仅 5100 父级，无薪酬页面与按钮。
- `fin_manager`、`fin_cashier`：无 5100、无 5140、无任何薪酬按钮。

## 三、补授明细（仅 tenant_id = 1）

脚本：`out/overnight-work/grantfix-role-menu.sql`（INSERT ... SELECT ... WHERE NOT EXISTS，幂等，不删除既有行）。

### 3.1 新增菜单行（1 行）

| 菜单 id | 名称 | 权限串 | parent | type | sort |
| --- | --- | --- | --- | --- | --- |
| 13552 | 供应商退货单完成 | `mes:wm-return-vendor:finish` | 1224 | 3 | 7 |

说明：该行是 `role_menu` 授权的前置数据；不新增则“补授 finish”无菜单可挂。菜单为全局表，但未给租户 100 任何角色授予该行，租户 100 菜单树不受影响。

### 3.2 新增角色授权（13 行）

| 角色 | 新增菜单 | 权限串 |
| --- | --- | --- |
| wh_staff | 13552 | `mes:wm-return-vendor:finish` |
| hr_staff | 5140 | 页面（薪酬核算） |
| hr_staff | 5141 | `system:hr-payroll:query` |
| hr_staff | 5142 | `system:hr-payroll:update` |
| hr_staff | 5143 | `system:hr-payroll:create` |
| fin_manager | 5100 | 父级（人力资源） |
| fin_manager | 5140 | 页面（薪酬核算） |
| fin_manager | 5141 | `system:hr-payroll:query` |
| fin_manager | 5144 | `system:hr-payroll:review` |
| fin_cashier | 5100 | 父级（人力资源） |
| fin_cashier | 5140 | 页面（薪酬核算） |
| fin_cashier | 5141 | `system:hr-payroll:query` |
| fin_cashier | 13486 | `system:hr-payroll:pay` |

未补授：`mes:wm-return-vendor:delete/export/update-status`、payroll 的 delete/export 均未授予任何业务角色；super_admin 原有授权未动。

## 四、复验矩阵（租户 1，真实登录）

登录方式：`POST /admin-api/system/auth/login`（tenant-id: 1），读取 `GET /system/auth/get-permission-info` 的 `permissions` 与菜单树；未改密码、未改业务单据。

| 账号 | 角色 | 供应商退货 finish | 薪酬 query | 薪酬 create/update | 薪酬 review | 薪酬 pay | 薪酬页面在菜单树 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| wangfang | wh_staff | ✅ | — | — | — | — | — |
| zhouhui | fin_manager | — | ✅ | — | ✅ | ❌ | ✅ 5100→5140 |
| qianli | fin_cashier | — | ✅ | — | ❌ | ✅ | ✅ 5100→5140 |
| luodan | hr_staff | — | ✅ | ✅（create+update） | ❌ | ❌ | ✅ 5100→5140 |

实际权限串回读：
- wangfang：`mes:wm-return-vendor:finish,update,query,create`，菜单树含 `1224 采购退货`。
- zhouhui：`system:hr-payroll:query,review`，菜单树含 `5100 人力资源 → 5140 薪酬核算`。
- qianli：`system:hr-payroll:pay,query`，菜单树含 `5100 → 5140`。
- luodan：`system:hr-payroll:query,create,update`，菜单树含 `5100 → 5140`。

供应商退货点通验证：
- `GET /mes/wm/return-vendor/page` 以 wangfang 调用返回 `code=0`（页面可见可查询）。
- `PUT /mes/wm/return-vendor/finish?id=0` 未被 403 拦截（进入业务层后返回系统异常，因该租户库内无退货单、id=0 不存在）；按硬约束未对任何真实单据执行完成动作，避免改业务数据。结论：finish 已具备调用权限，按钮可见性由权限串回读确认。

## 五、租户 100 声明

- 补授 SQL 全部限定 `tenant_id = 1`；`system_role_menu` 中 `tenant_id=100` 且 `menu_id=13552` 的行数为 **0**。
- 租户 100 的既有授权（含 hr_staff/5100 等）未修改、未删除；`system_menu` 新增行是全局字典式按钮定义，未授予租户 100 任何角色。
- 未登录、未修改租户 100 的任何账号或业务数据。

## 六、交付

- SQL：`out/overnight-work/grantfix-role-menu.sql`
- 报告：`out/overnight-work/final-report-grantfix.md`（本文件）
- 无代码改动、无新 jar。
- 文档/脚本提交后推送 `myhub snapshot:main`；远端最终 HEAD 以 `git ls-remote myhub refs/heads/main` 为准。
- 缓存：已清理租户 1 的 `menu_role_ids:1:*` 及 `permission_menu_ids` 中与 `mes:wm-return-vendor:*`、`system:hr-payroll:*` 相关的键；未删其它缓存。