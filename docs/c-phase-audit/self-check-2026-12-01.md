# C 期菜单迁移 · 深度自查报告（self-check-2026-12-01）

- 主审指令：2026-12-01 02:03（C 期执行完成后深度自查，只报告不修复）
- 自治执行窗口：02:04 → 08:34（02:10–08:30 期间因口令问题被主审"暂停"，服务未中断）
- 范围：正式库 `ruoyi-vue-pro`、Redis 6379、后端 48082、工程 `E:\xm\yudao-vue-pro`（HEAD `994c14de`）
- 性质：**只读自查**。未改任何代码与数据；仅新增本目录两个文件（本报告 + run-log 副本）
- 伴生材料：`E:\xm\backup\rebuild-scripts\out\c-phase-work\`（run-log 原件、c4-field-diff-report.md、c5-api-spotcheck.js 等）

## 0. 结论摘要

| 项 | 结论 |
|---|---|
| 迁移结果独立复核 | **PASS**：699 / 646 / 2105+2105 / 13519–13534 全对位 / 9 串存活 / 577 零变化 / 106 仅目标字段 |
| 授权与缓存 | 授权 **PASS**（4 行逐行列出）；接口级抽验 **未执行（缺口令）**，已备脚本 |
| 回归基线 | infra / erp / mes 与基线一致；system 多 1 个 Failure，已定位为测试时间边界抖动（单独重跑全绿） |
| 红线 | **PASS**：仓库 0 改动，7 个红线相关文件 blob = HEAD，最后改动均在 11-28 |
| 产物完整性 | **PASS**：备份 SHA256 一致；导出抽查 10/10；定稿 21/21 |
| 环境状态 | **PASS**：Redis 配置在位；3306 / 6379 / 48082 全 UP |

问题分级：**必须修 0 / 建议 6 / 存疑 1**（见 §7）。

## 1. 迁移结果独立复核（重新查库，02:04:38）

| 项 | 复核值 | 与预期 |
|---|---|---|
| system_menu | 总行 862 = 活跃 **699** + 逻辑删除 163；启用 **646** / 停用 53；id 1–13534 | ✓ |
| system_role_menu | 租户 1 **2105** 行（a2-migrate 112 + a2-grant 2，29 角色）；租户 100 **2105**（同构） | ✓ |
| id 13519–13534 | 16 个逐个列出（工作台 / 协同办公 / 销售业务 / 客户档案 / 采购业务 / 供应商档案 / 物料基础 / 生产基础 / 生产执行 / 基础设置 / 检验作业 / 公告消息 / 考勤 / 账号与权限 / 退款单 13533 / 确认退款完成 13534），name / parent_id / type / path / permission / component / icon / sort 全部与 `a2-final-mapping.json` newNodes 逐字段一致，status=0，creator a2-migrate | ✓ |
| 9 串 dept/post 权限 | `system:dept:{query,create,update,delete}` → 39–42 挂 5111；`system:post:{query,create,update,delete,export}` → 43–47 挂 5112；每串恰 1 个启用携带者，每串两租户各 3 个角色持有 | ✓ |
| 字段级 diff 重跑（`c4-field-diff.js`，备份表 vs 现表，19 列） | F1 非触碰 **577** 节点全字段零变化；F2 163 逻辑删除行零变化；F3 触碰 **106** 节点变化列仅 parent_id×83 / name×13 / sort×10 / path×5 / status×21 / visible×1 + updater / update_time×106，13 字段 = 目标树；F4 16 节点对位；F5 总账 683→699 | ✓ PASS 5 / FAIL 0 |
| 备份表 | `bak_a2_system_menu_20261130` 846、`bak_a2_system_role_menu_20261130` 3982（精确 COUNT）；CHECKSUM 4272519927 / 1044496859 与 C2 一致 | ✓ |

## 2. 授权与缓存复核

**13534 `erp:sale-return:confirm-refund` 有效授权 4 行（逐行）：**

| role_menu.id | 租户 | role_id | 角色 | 实际持有人（用户 id / 用户名） | creator |
|---|---|---|---|---|---|
| 31519 | 1 | 20122 | fin_manager 财务经理 | 9526 zhouhui | a2-grant |
| 31520 | 1 | 20123 | fin_accountant 财务会计 | 9527 linjing、9728 wufang、9722 huyingzhen01 | a2-grant |
| 31517 | 100 | 10122 | fin_manager 财务经理 | 9033 zhouhui | a2-grant |
| 31518 | 100 | 10123 | fin_accountant 财务会计 | 9034 wufang、9035 linjing、9229 huyingzhen01 | a2-grant |

fin_cashier / fin_cost 持有 13534 = 0（符合裁定）。

**缓存状态**：02:01:24 清理 9 个 key 后 DBSIZE 55；02:07:55 复扫出现 5 个新 key（`menu_role_ids:100:13492`、`menu_role_ids:1:13492`、`user_role_ids:9007`、`user_role_ids:9500`、`permission_menu_ids:system:mail:query`），idle ≈ 11 s，DBSIZE 60。归属 admin(9500) 与 9007；`system_users.login_date` 01:00 后无新登录 → 某个已打开的前端页面在用旧 token 轮询刷新。这些缓存重建于迁移与授权**之后**，为新状态，无害。

**接口级抽验：未执行。** 原因：财务账号口令按约定只经环境变量临时传入，本地与历史会话均无留存；向主审索要时收到"暂停"。已备好 `c-phase-work/c5-api-spotcheck.js`（口令走 `FIN_USERNAME / FIN_PASSWORD / NEG_USERNAME / NEG_PASSWORD` 环境变量，一条命令完成正向 + 负向抽验）。
替代验证（DB 层，即后端 `hasAnyPermissions` 的输入）：zhouhui / linjing / wufang / huyingzhen01 对 13534 及父链 651 / 13521 / 693 / 13533 持有均为 1；qianli（fin_cashier）全部不持有。

## 3. 回归基线对位

命令：`mvn -o -B test -Dmaven.test.failure.ignore=true -pl yudao-module-infra,yudao-module-system,yudao-module-erp,yudao-module-mes -am -Dmaven.repo.local=E:\xm\.m2\repository`（jdk17），02:09 → 02:11:39，BUILD SUCCESS。基线：`out/94-final-regression.log`（11-30 21:16）。

| 模块 | 本次 | 基线 | 对位 |
|---|---|---|---|
| framework 各 starter | 51 / 4 / 29 / 1 / 9 / 21 / 43 全绿 | 同 | 一致 |
| infra | 227，F2，E0，S10 | 227，F2，E0，S10 | 一致（CodegenServiceImplTest.testUpdateCodegen_success、CodegenEngineUniappTest.testExecute_treeSearch） |
| system | 497，**F1**，E85，S8 | 497，F0，E85，S8 | **多 1 Failure**（下详）；85 Error 集合逐一相同 |
| erp | 75，F0，E0 | 75，F0，E0 | 一致 |
| mes | 222，F0，E2 | 222，F0，E2 | 一致（MesWmMaterialStockServiceImplTest ×2） |

**差异说明**：
- system 多出的 1 个 Failure = `OAuth2TokenServiceImplTest.testGetAccessTokenPage:324 expected: <1> but was: <2>`。测试第 314 行插入 `expiresTime = now()` 的"已过期"令牌，预期被过滤；插入与查询落在同一秒内时该令牌被当作未过期。该测试使用内嵌 H2，与正式库 / Redis 无关；4 份历史日志均绿；代码未动。**单独重跑该测试类 13/13 全绿** → 判定为时间边界抖动，非回归。
- erp：任务书所述"61"为 L75 之前旧基线（`93-a1` / `94-k1` 日志）；L75 新增 14 个用例后，`94-l75-erp-regression` 与 `94-final-regression` 均为 75 全绿。本次 75 全绿与最新基线一致。

## 4. 红线复核

- `git status --porcelain --untracked-files=all` → 0 行；HEAD `994c14de` = `myhub/main`，0 ahead / 0 behind；HEAD 提交时间 2026-11-30 21:17:16，早于 C 期
- 回归套件运行后工作区仍 0 改动（`target/` 在 ignore 内）

| 红线 | 定位 | 工作区 blob = HEAD | 最后改动 |
|---|---|---|---|
| updateStockCountReserved | ErpStockServiceImpl.java:89（接口 ErpStockService.java:69） | SAME `11fe6a9194d3` | 93cf9e31 2026-11-28 |
| updateSaleOrderDeliveryStatus | ErpSaleOrderServiceImpl.java:208（调用点 ErpSaleOutServiceImpl.java） | SAME `8bc9150d0f7c` / `f174ce6b869a` | 2026-11-28 |
| MES erp_return_no / erp_out_no 联动 | MesWmProductSalesMapper.java（+ MesWmProductSalesPageReqVO、ErpSaleShipmentCarrierEvent） | SAME `cf5cf1fe9404` / `d6d20774cad7` | 2026-11-28 |
| 退货审批流 | ErpSaleReturnController.java + ErpSaleReturnService(Impl).java | SAME `cfc940b5d032` | — |
| flow-check 事件类 | ErpSaleOrderFlowCheckEvent.java | SAME `6193e27fee5a` | b7dbd41e 2026-11-28 |

## 5. 产物完整性

- 备份：`E:\xm\backup\c-phase-pre-20261201-015634.sql` 在位，3,894,275 B（01:56:36）；SHA256 `ecf0e62328ffea08c08f7ec2d26967e1e1f948bedc6aa117096ab67dad893f3d` = run-log C2 记录
- `c5-role-usernames.md` 抽查 5 行（linjing / qianli / weixinhui01 / gaoxiang / huyingzhen01）：用户名、姓名、部门、职务与库 **5/5** 一致
- `c5-menu-paths.md` 抽查 5 行（13519 `/workbench`、736 `/workbench/home`、672 `/sales/business/order`、13534 `/sales/business/return`、13533 `/finance/sale-refund`）：与库递归拼接 **5/5** 一致（根 path 无前导 `/` 时按文档口径补 `/`；按钮取所在页路径）
- 定稿 `out\a2-final\`：`sha256sum -c a2-final-sha256-all.txt` **21/21 OK**；目录内无任何文件 mtime 晚于 2026-12-01 00:00

## 6. 环境状态

| 项 | 状态 |
|---|---|
| MySQL 3306 | UP（mysqld PID 6364 / 7332，11-30 16:04 起） |
| Redis 6379 | UP（redis-server PID 35580，12-01 01:17:06 起）；配置文件 L220 `save ""`、L236 `stop-writes-on-bgsave-error no`；运行时 `CONFIG GET` 一致；appendonly no |
| 后端 48082 | UP（java PID 6092，01:17:07 起，jar 11-30 21:04:34，`--server.port=48082`） |

## 7. 问题分级（只报告，不修复）

**必须修：无。** 迁移层面零异常。

**建议：**
1. `OAuth2TokenServiceImplTest.testGetAccessTokenPage` 存在时间边界抖动（插入"已过期"令牌用 `now()`，与查询同秒即误判）。建议后续把该夹具改为 `now().minusMinutes(1)`；不在本轮范围。
2. `E:\xm\redis\redis-cli.exe`（5.0.14.1）的 `--scan` 在本机无任何输出，会误导为"0 个 key"。建议清缓存一律用手动游标 `SCAN cursor MATCH pattern COUNT n`（本次已按此口径完成）。
3. `E:\xm\start-backend.bat` 不转发参数，直接追加 `--server.port=48082` 会落到 48080。建议 bat 增加 `%*` 转发（本轮未改 bat，以复刻命令行方式启动）。
4. 回归套件需带 `-Dmaven.test.failure.ignore=true` 才能跑完四模块，否则 infra 两个存量失败后会跳过 system / erp / mes。建议写入回归口径文档。
5. 任务书的 erp 基线"61"已过期，现行基线为 75（L75 后）。建议更新基线记录，避免后续误判。
6. `information_schema.TABLES.TABLE_ROWS` 对 `bak_a2_system_role_menu_20261130` 显示 4117（InnoDB 估算），与精确 3982 不符；核对备份行数一律用 `COUNT(*)` / `CHECKSUM TABLE`。

**存疑：**
1. 接口级抽验未执行：财务账号权限"实际生效"目前只有 DB 层替代验证 + 校验器结论，尚无一次真实 `get-permission-info` 调用证据。待主审提供口令（或自行运行 `c5-api-spotcheck.js`）后补入。

## 8. 自查过程备注（诚实记录）

- 回归套件共启动 5 次：前 3 次因我的命令笔误（`date` 引号、未 cd 工程根 ×2）即刻失败，无副作用；第 4 次缺 failure.ignore 仅跑完 infra；第 5 次完整跑通。
- 向主审索要口令的提问收到"暂停"，此后约 6 小时无操作；服务全程存活。
- 本轮未改任何代码、未提交任何代码改动；新增文件仅 `docs/c-phase-audit/` 下两份。

等待主审与 DeepSeek 双审。
