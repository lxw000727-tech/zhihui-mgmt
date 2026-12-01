# C 期执行日志（c-phase-run-log）

- 会话：后端夜间任务（2026-12-01，接手自 01:12 诊断会话，状态 A）
- 工程 HEAD：994c14de（工作区 0 改动）；定稿目录 `out/a2-final/` 零改动；校验器只在 `out/c-phase-work/` 运行
- 凭据：仅经环境变量 MYSQL_PWD 传递，不回显、不落盘
- 格式：时间 | 动作 | 关键数字 | 结论（追加式，不改写既有条目）

---

## C0 开工探活与前置核验 — 2026-12-01 01:56

| 项 | 结果 |
|---|---|
| MySQL 3306 | UP |
| Redis 6379 | UP（PID 35580，01:17 由诊断会话续启，加载 dump.rdb） |
| 后端 48082 | UP（PID 6092，01:17 续启，jar 11-30 21:04:34） |
| git HEAD | 994c14de，`git status --porcelain` 0 行 |
| 工作副本 vs 定稿 | 10 个核心文件 `cmp` 逐字节 SAME；`a2-final-sha256.txt` 声明的 7 个哈希全部吻合 |
| 库内基线（01:12 诊断 + 续启后复核） | system_menu 活跃 683 / 启用 651 / MAX(id)=13518；role_menu 租户 1 = 1991、租户 100 = 1991；13519–13534 全空；bak_a2_* 0 张；无 a2_final_* 残留过程 |
| 工具 | mysql / mysqldump 8.4.5（D:\develop\app\mysql-8.4.5-winx64\bin）；node v22.23.4 |

偏差项记录：README §5 第 1 条要求"维护窗口停后端写入"，本轮按主审指令保持后端在线（由本会话托管）。迁移段只触碰 system_menu / system_role_menu，后端运行期不写这两表；权限派生缓存在 C5 授权后统一 SCAN+DEL。

结论：C0 PASS，进入 C2。

## C2 备份 — 2026-12-01 01:56:34 → 01:56:54

**C2-a 全库 mysqldump**

| 项 | 值 |
|---|---|
| 文件 | `E:\xm\backup\c-phase-pre-20261201-015634.sql` |
| 参数 | `--single-transaction --routines --triggers --events --default-character-set=utf8mb4`，库名 `ruoyi-vue-pro` |
| 退出码 / 耗时 | 0 / 2 s（01:56:34 → 01:56:36）；stderr 为空；末行 `-- Dump completed on 2026-12-01 1:56:36` |
| 大小 | 3,894,275 字节 |
| SHA256 | `ecf0e62328ffea08c08f7ec2d26967e1e1f948bedc6aa117096ab67dad893f3d` |
| GTID_PURGED | 无（可直接还原） |
| dump 内 DDL | CREATE TABLE 共 359 张；system_menu / system_role_menu / system_role / system_users 四表 DDL 均在 |
| 四表行数（dump 后只读） | system_menu **846**；system_role_menu **3982**；system_role **58**；system_users **460** |

**C2-b 备份段 a2-final-01-backup.sql（工作副本执行）**

| 项 | 值 |
|---|---|
| 退出码 | 0；输出 `system_menu 846 / 846`、`system_role_menu 3982 / 3982`（src_rows / bak_rows） |
| 备份表 | `bak_a2_system_menu_20261130`（846 行；活跃 683 / 启用 651 / MAX(id)=13518）；`bak_a2_system_role_menu_20261130`（3982 行；租户 1 = 1991、租户 100 = 1991 有效） |
| CHECKSUM TABLE | system_menu = bak：**4272519927**；system_role_menu = bak：**1044496859**（源与备份完全一致） |
| 过程残留 | 仅 `sp_sync_product_master`（既有业务过程）；`a2_final_backup` 已随脚本末尾 DROP 清除 |
| 现场核对 | 菜单活跃 683 / 启用 651 / MAX(id)=13518；13519–13534 占用 0（备份段对源表零改动） |

备注：执行输出中的 `Note (Code 1305): PROCEDURE … a2_final_backup does not exist` 来自文件头 `DROP PROCEDURE IF EXISTS`，属预期提示。核对脚本中有一行只读 SELECT 因 `CHECKSUM TABLE` 误写入 CONCAT 而报 1064（我的脚本笔误，未触碰任何对象），紧随其后的正式 `CHECKSUM TABLE` 已正常完成。

结论：C2 PASS（备份指纹成立、bak_rows = src_rows），进入 C3。

## C3 迁移段 — 2026-12-01 01:57:16 → 01:57:17

| 项 | 值 |
|---|---|
| 脚本 | `c-phase-work/a2-final-02-migrate.sql`（与定稿逐字节一致，sha256 前缀 325a964368b6）；单事务存储过程 `a2_final_migrate` |
| 命令 | `mysql -vvv --show-warnings -h127.0.0.1 -P3306 -uroot --default-character-set=utf8mb4 -D ruoyi-vue-pro < a2-final-02-migrate.sql` |
| 退出码 / 耗时 | **0** / 1 s；完整输出 934 行落 `c3-migrate-stdout.txt`；无 ERROR 行（grep 命中的 SIGNAL 全为 `-vvv` 回显的脚本文本） |
| P6 提交前核对（过程自带结果集） | active_menu_count **699/699**；enabled_menu_count **646/646**；dept_post_perm_survivors **9/9**；role_menu_rows_t1 **2103/2103**；role_menu_rows_t100 **2103/2103** |
| 库内核对（提交后只读） | system_menu 活跃 **699** / 启用 **646** / MAX(id)=13534；role_menu 租户 1 = **2103**、租户 100 = **2103**；13519–13534 占用 **16**（creator 全为 `a2-migrate`）；每租户 menu_id 13519–13534 有效授权 **94** 行 |
| 过程残留 | 仅 `sp_sync_product_master`；`a2_final_migrate` 已随脚本末尾 DROP 清除 |
| 与预期差 | 无。+112 = 新节点授权 94 + 祖先补齐 18（2103 − 1991 = 112 ✓） |

结论：C3 PASS，迁移已提交。进入 C4。

## C4 post 校验 + 字段级 diff — 2026-12-01 01:58:15 → 01:59:30

**C4-a 校验器 post 模式（c-phase-work 副本运行）**

| 项 | 值 |
|---|---|
| 命令 | `cd out/c-phase-work && A2_DB=ruoyi-vue-pro node a2-final-04-validate.js post`（副本与定稿逐字节一致，sha256 前缀 6f8f8cfeb4eb） |
| 退出码 / 结论 | **0** ｜ **PASS 9 / NOTE 0 / INFO 0 / FAIL 0** |
| 报告 | `c-phase-work/a2-final-05-validate-report-post.md`（01:58:15，2393 字节）；控制台输出 `c4-post-stdout.txt` |
| Q1 | 699 节点 13 字段全部 = 目标树，无多余无缺失 |
| Q2 | 启用 **646** = 预期 |
| Q3 / Q4 | parent 全部存在；无环；最大深度 4 |
| Q5 | status 0→1 恰好 21 个（停用 15 + 级联 6），其余 662 个既有节点 status 不变；16 新建 status=0 |
| Q6 / Q6b | 5 退款按钮 parent=13533；9 部门/岗位按钮 parent=5111/5112 保持启用；**9 串权限各恰 1 个启用节点承接（39–47）**，持有者 6 角色零失效；683 既有节点 permission / component / type 零变更 |
| Q7 | role_menu 租户 1 = **2103**、租户 100 = **2103**；每租户 a2-migrate 112 行（新建节点 94 + G3 既有目录 18）；逐节点逐角色与 expected.json 一致；无重复行 |
| Q8 | 4206 条有效授权父链闭包完整，无悬空 |

备注：报告首行"校验脚本：out/a2-final/…"为校验器内硬编码的自述字符串；实际运行位置为 `out/c-phase-work/`（脚本以 `__dirname` 定位输入文件），与主审"校验器只在工作副本运行"要求一致。

**C4-b 字段级 diff（`c4-field-diff.js`，本轮新建的只读脚本；迁移前 = bak_a2_system_menu_20261130，迁移后 = system_menu，19 列逐行）**

| 项 | 结果 |
|---|---|
| F1 非触碰活跃节点 | **PASS** — **577** 个节点 × 19 列（含 updater / update_time）与备份表逐字节一致 |
| F2 既有逻辑删除行 | PASS — 163 行全字段一致 |
| F3 触碰 106 节点 | **PASS** — 变化列仅落在 parent_id×83、name×13、sort×10、path×5、status×21、visible×1 及 updater / update_time×106；updater 全部 = `a2-migrate`；迁移后 13 字段全部 = 目标树 |
| F4 新建 16 节点 | **PASS** — id 恰为 **13519–13534**，name / type / parent_id / path / icon / sort / component / component_name / permission 与 mapping.newNodes 逐字段一致，deleted=0，creator=`a2-migrate`；迁移后多出的行仅此 16 行 |
| F5 行数总账 | PASS — 活跃 683 → 699（+16），启用 646，总行 846 → 862 |
| 报告 | `c-phase-work/c4-field-diff-report.md`（含 16 新建节点明细表） |

备注：diff 脚本首跑时 F3/F4 误报 FAIL，原因是 mysql 批处理模式把 NULL 列输出为字面 `NULL` 而目标树用空串；仅修正脚本加载器的归一化（字面 `NULL` → null）后重跑即全 PASS，期间未触碰数据库。

结论：C4 PASS（校验器 FAIL 0 + 字段级 diff FAIL 0），进入 C5。

## C5 人工授权 + 清缓存 — 2026-12-01 02:00:27 → 02:01:24

**C5-① 反查（只读）**

| 项 | 值 |
|---|---|
| `permission='erp:sale-return:confirm-refund'` | 唯一命中 **id = 13534**（确认退款完成，parent 693，type 3，status 0，deleted 0，creator a2-migrate）→ 与要求 13534 相等，PASS |
| 前置核对 | 目标角色 20122 / 20123（租户 1）、10122 / 10123（租户 100）均 deleted=0；四角色均已持有父链 651 / 13521 / 693；13534 原有效授权 0 行；`system_role_menu.id` 为 auto_increment |

**C5-② 授权（a2-final-role-diff.md §5.1 第一条 INSERT 原文，单事务）**

| 项 | 值 |
|---|---|
| 执行 | 02:00:27，退出码 0；`Query OK, 4 rows affected`，`ROW_COUNT()=4`，Warnings 0；输出落 `c5-grant-stdout.txt` |
| 新增 4 行 | **31517**（租户 100，10122 fin_manager）、**31518**（租户 100，10123 fin_accountant）、**31519**（租户 1，20122 fin_manager）、**31520**（租户 1，20123 fin_accountant）；menu_id 均 13534；creator / updater = `a2-grant`；deleted = 0 |
| §5.1 规定核对语句 | `SELECT … WHERE menu_id=13534 AND deleted=0` → 4 行 = 角色数 4 |
| 负向核对 | fin_cashier / fin_cost 持有 13534 = 0（按裁定不授） |
| 补父链模板 | 未执行（父链已全持有，SELECT 核实，预期 0 行无需写） |
| 总账 | role_menu 有效行：租户 1 **2103 → 2105**，租户 100 **2103 → 2105**（各 +2） |

**C5-③ 清权限派生缓存（Redis 6379，无 requirepass；SCAN 游标循环 MATCH，逐个 DEL，未用 FLUSH）**

| 前缀 | 命中 | key 名单（均 string 类型，DEL 返回 1） |
|---|---|---|
| `menu_role_ids:*` | 4 | menu_role_ids:100:13492、menu_role_ids:1:13492、menu_role_ids:1:23、menu_role_ids:1:30 |
| `user_role_ids:*` | 2 | user_role_ids:9007、user_role_ids:9500 |
| `permission_menu_ids:*` | 3 | permission_menu_ids:system:mail:query、permission_menu_ids:system:role:query、permission_menu_ids:system:user:query |

- 复扫：三类前缀 remaining 均 0；DBSIZE **64 → 55**（差 9 = 删除数）；名单落 `c5-cache-keys-deleted.txt`
- 备注：首次用 `redis-cli --scan` 扫描返回 0（该 redis-cli 5.0.14.1 在本机 `--scan` 无输出，连不带 pattern 也为空），随后用 `KEYS '*'` 只读核对发现缓存 key 实际存在，遂改为手动游标 `SCAN cursor MATCH pattern COUNT 1000` 循环后才正确完成。期间未执行任何 FLUSH。

结论：C5 PASS。进入 C6。

## C6 只读导出 — 2026-12-01 02:02:18 → 02:02:19

| 文件 | 内容 |
|---|---|
| `c5-role-usernames.md`（2,018 B） | 租户 1 四角色持有账号 **12 个**（12 个 user-role 对，无一人多角色）：fin_accountant 3（linjing 林静 / wufang 吴芳 / huyingzhen01 胡莹珍，均财务部）；fin_cashier 1（qianli 钱丽，财务部）；hr_staff 6（luodan 罗丹、weixinhui01 韦新慧、leiyaoguo01 雷瑶国、zoujunguo01 邹俊国、xiongruibo01 熊锐波、houchaoxue01 侯超雪，均人力资源部）；sys_admin 2（gaoxiang 高翔、xuefengxin01 薛丰鑫，均信息部）。含用户名、姓名、部门、职务、状态 |
| `c5-menu-paths.md`（62,104 B） | 迁移后活跃节点 **699** 个（启用 646 / 停用 53），15 个根，最大深度 4；树前序排列，含 id / 层级 / 名称 / 类型 / fullPath / 状态 / parent_id / sort。按钮 fullPath 为所在页面路径 |

导出脚本 `c6-export.js`（只读，本轮新建）。

## 收尾核验 — 2026-12-01 02:02:31

- 服务：3306 / 6379 / 48082 全部 UP（本会话托管，未关闭）
- 正式库最终态：system_menu 活跃 **699** / 启用 **646** / MAX(id)=13534；role_menu 租户 1 = **2105**、租户 100 = **2105**（各含 a2-migrate 112 + a2-grant 2）；13534 有效授权 4 行；bak_a2_* 2 张保留；例程仅 `sp_sync_product_master`
- 定稿目录 `out/a2-final/`：`sha256sum -c a2-final-sha256.txt` 7 文件全部一致（零改动）
- 克隆库 `ruoyi-vue-pro-clone`：本会话所有命令均未引用（零触碰）
- 工程：HEAD 994c14de，工作区 0 改动，未提交
- 凭据：全程经 MYSQL_PWD 环境变量，未回显、未落盘
- 未执行：03 回滚段（C4 全部通过，无需回滚）；未建 FAILED 标记

## 汇总

| 步骤 | 结论 | 关键数字 |
|---|---|---|
| C2 备份 | PASS | dump `c-phase-pre-20261201-015634.sql` 3,894,275 B，SHA256 `ecf0e623…893f3d`；四表 846 / 3982 / 58 / 460；bak_rows = src_rows；CHECKSUM 源=备份 |
| C3 迁移 | PASS（已提交） | 退出码 0；P6 核对 699 / 646 / 9 / 2103 / 2103 |
| C4 校验 | PASS | 校验器 post PASS 9 / FAIL 0；字段级 diff PASS 5 / FAIL 0（577 零变化、106 仅目标字段、13519–13534 逐个对位） |
| C5 授权 | PASS | 13534 反查 = 13534；新增 4 行（31517–31520）；缓存 DEL 9 key，DBSIZE 64 → 55 |
| C6 导出 | 完成 | `c5-role-usernames.md`、`c5-menu-paths.md` |

**C 期菜单迁移：全部完成。**

## 深度自查（主审 02:03 下达）— 2026-12-01 02:04 起

### A1 迁移结果独立复核（重新查库 02:04:38，未抄前值）— PASS

| 项 | 复核值 |
|---|---|
| system_menu | 总行 862（deleted=0 **699** / deleted=1 163）；启用 **646** / 停用 53；id 范围 1–13534 |
| system_role_menu | 租户 1：2105 行（a2-migrate 112 + a2-grant 2，29 角色）；租户 100：2105 行（同构） |
| 13519–13534 | 16 个逐个列出，name / parent / type / path / permission / component / icon / sort / status 全部在位、启用、creator a2-migrate |
| 9 串 dept/post 权限 | `system:dept:{query,create,update,delete}`、`system:post:{query,create,update,delete,export}` 各恰 1 个启用携带者：39–42 挂 5111，43–47 挂 5112；每串两租户各 3 个角色持有 |
| 字段级 diff 重跑（02:04:46） | PASS 5 / FAIL 0：F1 577 节点 × 19 列零变化；F2 163 逻辑删除行零变化；F3 106 节点变化列 parent_id×83 / name×13 / sort×10 / path×5 / status×21 / visible×1 + updater/update_time×106；F4 16 节点逐个对位；F5 总账 683→699 |
| 备份表 | 精确 COUNT 846 / 3982；CHECKSUM 4272519927 / 1044496859（与 C2 一致）。备注：`information_schema.TABLES.TABLE_ROWS` 对 bak_role_menu 显示 4117，属 InnoDB 估算值，精确计数为 3982 |

### A2 授权与缓存复核（部分）— 授权 PASS；接口级抽验待口令

- 13534 有效授权 4 行：31519（租户 1，20122 fin_manager，持有人 9526 zhouhui）、31520（租户 1，20123 fin_accountant，持有人 9527 linjing / 9728 wufang / 9722 huyingzhen01）、31517（租户 100，10122 fin_manager，9033 zhouhui）、31518（租户 100，10123 fin_accountant，9034 wufang / 9035 linjing / 9229 huyingzhen01）
- 缓存：02:01:24 清理后 DBSIZE 55；02:07:55 复扫发现 5 个新 key（menu_role_ids:100:13492、menu_role_ids:1:13492、user_role_ids:9007、user_role_ids:9500、permission_menu_ids:system:mail:query），idle ≈ 11 s，DBSIZE 60。归属 admin(9500) 与 9007，`system_users.login_date` 01:00 后无新登录 → 某个已打开的前端页面在用旧 token 轮询刷新，缓存重建于迁移与授权之后，为新状态，无害
- DB 层替代验证（后端 hasAnyPermissions 的输入）：zhouhui / linjing / wufang / huyingzhen01 对 13534 / 651 / 13521 / 693 / 13533 持有均为 1；qianli（fin_cashier）全部不持有
- 接口级抽验：**未执行** —— 本地与历史会话均无财务账号口令（口令按约定只经环境变量临时传入）。已备好 `c5-api-spotcheck.js`（FIN_USERNAME / FIN_PASSWORD / NEG_USERNAME / NEG_PASSWORD 环境变量，一条命令完成正向 + 负向抽验），待主审提供口令后执行

### A4 红线复核 — PASS

- `git status --porcelain --untracked-files=all` 0 行；HEAD 994c14de = myhub/main，0 ahead / 0 behind；HEAD 提交时间 2026-11-30 21:17:16，早于 C 期
- 红线相关 7 个文件工作区 blob = HEAD（SAME）：ErpStockServiceImpl `11fe6a9194d3`、ErpSaleOrderServiceImpl `8bc9150d0f7c`、ErpSaleOutServiceImpl `f174ce6b869a`、ErpSaleOrderFlowCheckEvent `6193e27fee5a`、ErpSaleReturnController `cfc940b5d032`、ErpSaleShipmentCarrierEvent `d6d20774cad7`、MesWmProductSalesMapper `cf5cf1fe9404`；最后改动提交均在 2026-11-28（93cf9e31 / b7dbd41e）
- 红线定位：`updateStockCountReserved` ErpStockServiceImpl.java:89；`updateSaleOrderDeliveryStatus` ErpSaleOrderServiceImpl.java:208；MES erp_return_no/erp_out_no 联动 MesWmProductSalesMapper.java；退货审批流 ErpSaleReturnController + ErpSaleReturnServiceImpl；flow-check 事件类 ErpSaleOrderFlowCheckEvent.java

### A5 产物完整性 — PASS

- 备份文件在位：`E:\xm\backup\c-phase-pre-20261201-015634.sql` 3,894,275 B（01:56:36），SHA256 `ecf0e62328ffea08c08f7ec2d26967e1e1f948bedc6aa117096ab67dad893f3d` = run-log C2 记录
- `c5-role-usernames.md` 抽查 5 行（linjing / qianli / weixinhui01 / gaoxiang / huyingzhen01）：用户名、姓名、部门、职务与库 5/5 一致
- `c5-menu-paths.md` 抽查 5 行（13519 / 736 / 672 / 13534 / 13533）：fullPath 与库递归拼接 5/5 一致（根 path 无前导 `/` 时按文档口径补 `/`；按钮取所在页路径）
- 定稿 `out/a2-final/`：`sha256sum -c a2-final-sha256-all.txt` **21/21 OK**；目录内无任何文件 mtime 晚于 2026-12-01 00:00

### A6 环境状态 — PASS

- Redis：配置文件第 220 行 `save ""`、第 236 行 `stop-writes-on-bgsave-error no`；运行时 `CONFIG GET` 同为 `save ""` / `no`；appendonly no
- 端口：3306 UP（mysqld PID 6364 / 7332）、6379 UP（redis-server PID 35580，01:17:06 起）、48082 UP（java PID 6092，01:17:07 起）

### A3 回归基线对位 — 1 项差异已定位为抖动

- 命令（工程根）：`mvn -o -B test -Dmaven.test.failure.ignore=true -pl yudao-module-infra,yudao-module-system,yudao-module-erp,yudao-module-mes -am -Dmaven.repo.local=E:\xm\.m2\repository`；JAVA_HOME jdk17；02:09 → 02:11:39，Total time 02:25 min，BUILD SUCCESS；日志 `out/_c-phase-audit-regression.log`
- 备注：首跑未带 failure.ignore，infra 两个存量失败后 surefire 跳过后续模块（infra 227/F2/S10 与基线一致）；补参数后完整跑通。期间三次启动失败均为我的命令笔误（引号、漏 cd），无副作用

| 模块 | 本次 | 基线（94-final-regression.log） | 对位 |
|---|---|---|---|
| framework 各 starter | 51 / 4 / 29 / 1 / 9 / 21 / 43，全绿 | 同 | 一致 |
| infra | 227，F2，E0，S10 | 227，F2，E0，S10 | 一致（同为 CodegenServiceImplTest.testUpdateCodegen_success、CodegenEngineUniappTest.testExecute_treeSearch） |
| system | 497，**F1**，E85，S8 | 497，F0，E85，S8 | **多 1 个 Failure**：OAuth2TokenServiceImplTest.testGetAccessTokenPage；其余 85 个 Error 集合与基线逐一相同 |
| erp | 75，F0，E0 | 75，F0，E0 | 一致。任务书所述"61"为 L75 之前旧基线（93-a1 / 94-k1 日志），L75 新增 14 个用例后为 75 |
| mes | 222，F0，E2 | 222，F0，E2 | 一致（MesWmMaterialStockServiceImplTest 2 个） |

- 差异定位：`OAuth2TokenServiceImplTest.testGetAccessTokenPage:324 expected: <1> but was: <2>`。测试第 314 行插入 `expiresTime = now()` 的"已过期"令牌，预期被过滤；插入与查询落在同一秒内时该令牌被当作未过期。该测试用内嵌 H2，与正式库 / Redis 无关；4 份历史日志均绿；代码未动。**单独重跑该类：13/13 全绿**（02:3x，日志 `out/_c-phase-audit-rerun-oauth2token.log`）→ 判定为时间边界抖动，非回归

### 深度自查结论

- 必须修：无（迁移层面零异常）
- 建议：见报告「问题分级」
- 存疑：接口级抽验未执行（缺口令）

<!-- APPEND-MARK -->
