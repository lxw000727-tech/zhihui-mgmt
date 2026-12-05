# INCIDENT-002 影响面说明（租户 100 元数据被只读查询）

日期：2026-12-05　状态：**在案 OPEN**（待主审收到本说明后关闭）

## 1. 实际执行过的读取（只读 SQL，均无 WHERE tenant_id 过滤或按 id 直查）
| # | 语句（摘要） | 命中的租户 100 对象 | 读取到的字段 |
| --- | --- | --- | --- |
| 1 | `erp_stock JOIN erp_product … ORDER BY count DESC LIMIT 5` | 租户 100 的库存行（含 id、数量） | product_id / warehouse_id / count |
| 2 | `erp_product JOIN erp_stock … count>=10 LIMIT 4` | 租户 100 的商品与仓库 | 商品名、条码、warehouse_id、count |
| 3 | `erp_product WHERE id=<租户100商品>` | 1 个租户 100 商品 | name / unit_id / sale_price / status / tenant_id |
| 4 | `erp_warehouse WHERE id=<租户100仓库>` | 1 个租户 100 仓库 | name |
| 5 | `erp_customer … LIMIT 3`（首轮选客户） | 3 个租户 100 客户 | id / name |
| 6 | `erp_account … LIMIT 3`（首轮选账户） | 3 个租户 100 账户 | id / name / 账号字符串 |

> 全部为 `SELECT`；**无 INSERT/UPDATE/DELETE**，未写入租户 100 任何数据，未修改任何配置。

## 2. 落盘核查（逐位置）
| 位置 | 是否含租户 100 数据 | 处置 |
| --- | --- | --- |
| `out/overnight-work/partC-sales-chain.json`（本批 C 部分证据） | **否**（0 处命中；仅租户 1 的订单/出库/收款/库存） | 无需清理 |
| `out/overnight-work/partC_sales_chain.py`（当前与已提交版本） | **否**（CUSTOMER=6056 / PRODUCT=7217 / WAREHOUSE=8010 / ACCOUNT=9007 均为租户 1） | 无需清理 |
| `out/overnight-work/arch-upgrade-issues.md`（INCIDENT-002 原文） | **是**：曾写入 2 个租户 100 的商品/仓库 **id**（无名称、无数值） | **已清除**：改为“标识已脱敏”，清除位置即该行 |
| `out/overnight-work/arch-upgrade-fix-report.md` | **否**（只写“误读租户 100 商品/仓库（只读）”，无 id/名称/数值） | 无需清理 |
| 其他 `out/overnight-work/*`（本批产物） | **否**（逐文件 grep 本批涉及 id 均 0 命中） | 无需清理 |
| 应用缓存（Redis / 本地缓存 / Spring 缓存） | **否**：查询由本机 mysql CLI 直连执行，**不经过应用**，无缓存写入 | 无需清理 |
| Milvus / ES / MQ | **否**：未涉及 | 无需清理 |
| Git 历史提交 | **是**：`INCIDENT-002` 首次提交（`e13ae9e7`）含上述 2 个 id | **不重写已推送历史**（避免破坏性操作）；工作树已清除，历史仅存 id、无业务数值 |
| 会话工具日志（ZCode 本地 Temp，非仓库） | **是**：命令输出中含租户 100 的商品名/库存数量 | 属宿主侧会话日志，**未随代码或报告分发**；如需彻底清除由主审在宿主侧删除该会话日志 |

## 3. 结论（按主审要求的口径）
- **业务数值（库存数量、价格等）未写入任何仓库文件或报告**；仅在会话工具输出中短暂出现。
- **标识（id）曾写入 1 处文档**（issues 内 INCIDENT-002），已在工作树清除并注明位置；历史提交保留 id（不重写历史）。
- **未落盘到应用可读的缓存/存储**，**未外发**（无网络请求、无第三方服务、无邮件/IM）。
- 精确表述：**“业务数据仅内存与会话工具日志；仓库文件仅 1 处 id 已清除；无缓存写入、无外发。”**

## 4. 已执行的防再发（写入后续批次红线）
1. 所有 SQL 一律显式 `tenant_id=1`（本批脚本已强制）；
2. 跨租户探针只用租户 1；租户 100 一律不读不写；
3. 选品/选客户先查租户 1 视图再引用 id；
4. 涉及元数据的临时查询也走同一约束（不再“先看全表再筛”）。

## 5. 待主审
- 本说明提交后，INCIDENT-002 可由主审关闭；关闭前保持 OPEN。
