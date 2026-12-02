# 后端窗口任务：MES 加固批 L166/L167/L168 最终报告

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`
- 基线 HEAD：`e016b25e`（ERP 加固批 L160–L163 已推送）
- 本批代码提交：`d9396d82`（fix(mes): L166-L168 完成态并发收口与到货分批收货）
- 验证日期：2026-12-02
- 硬约束执行：未改账号密码；未删既有业务数据；库结构仅新增 1 条字典值并落 SQL 脚本；48082 未操作；验证用 48083 且已停；标准路径 jar 已更新。

## 一、L166 完成态 CAS 统一整改

统一修法：在既有事务内先做「带原状态条件」的原子更新，`updated == 0` 立即抛业务异常回滚；随后才生成库存事务。下表「顺序」均指：校验 → CAS → 库存事务。

### 1.1 清单内 8 个方法

| 方法 | 文件:行 | 采用的顺序与说明 |
| --- | --- | --- |
| `finishItemReceipt` | `service/wm/itemreceipt/MesWmItemReceiptServiceImpl.java:174` | CAS(待入库→已完成) → **锁通知行推进到货状态** → 生成入库事务。通知推进可能因超收抛错，先于事务执行可少做无效写入，且同一事务回滚 CAS |
| `stockReturnSales` | `service/wm/returnsales/MesWmReturnSalesServiceImpl.java:158` | 明细上架完成校验 → CAS(待上架→已完成) → 入库事务 → ERP 售后回写 |
| `finishProductSales` | `service/wm/productsales/MesWmProductSalesServiceImpl.java:263` | L167 数量闭环校验 → CAS(待执行出库→已完成) → 扣减事务 → 释放预占 → 通知完成判定 |
| `finishProductReceipt` | `service/wm/productreceipt/MesWmProductReceiptServiceImpl.java:163` | L167 数量闭环校验 → CAS(待执行入库→已完成) → 虚拟线边库 OUT + 实仓 IN 事务 |
| `approveFeedback` | `service/pro/feedback/MesProFeedbackServiceImpl.java:143`（CAS 在 166 行） | 先算 keyFlag/checkFlag → CAS(审批中→FINISHED 或 UNCHECK) → 物料消耗/产出。必须先算目标态，否则 CAS 后再定态会留下中间态；质检分支 CAS 到 UNCHECK，不再二次 update 状态 |
| `finishItemConsume` | `service/wm/itemconsume/MesWmItemConsumeServiceImpl.java:177` | 原方法无状态校验且无事务注解，本批补 `@Transactional` + 存在校验 + 状态校验 → CAS(草稿→已完成) → 按明细扣减线边库 |
| `finishProductIssue` | `service/wm/productissue/MesWmProductIssueServiceImpl.java:153` | 明细/数量校验 → CAS(待执行领出→已完成，同时写领料日期) → 实际仓 OUT + 虚拟线边仓 IN |
| `finishReturnIssue` | `service/wm/returnissue/MesWmReturnIssueServiceImpl.java:185` | CAS(待执行退料→已完成) → 虚拟线边仓 OUT + 实际仓 IN |

### 1.2 全仓同型扫描补漏（7 个）

同为「先查状态 → 生成库存事务 → 无条件 updateById」，一并按同法处理：

| 方法 | 文件:行（CAS 行） |
| --- | --- |
| `finishMiscIssue` | `service/wm/miscissue/MesWmMiscIssueServiceImpl.java:122` |
| `finishMiscReceipt` | `service/wm/miscreceipt/MesWmMiscReceiptServiceImpl.java:118` |
| `finishOutsourceIssue` | `service/wm/outsourceissue/MesWmOutsourceIssueServiceImpl.java:175` |
| `finishOutsourceReceipt` | `service/wm/outsourcereceipt/MesWmOutsourceReceiptServiceImpl.java:189` |
| `finishReturnVendor` | `service/wm/returnvendor/MesWmReturnVendorServiceImpl.java:143` |
| `finishTransfer` | `service/wm/transfer/MesWmTransferServiceImpl.java:167` |
| `finishProductProduce` | `service/wm/productproduce/MesWmProductProduceServiceImpl.java:80` |

说明：其余 `updateById` 状态推进（submit/approve/cancel 等）不产生库存事务，重复点击最多覆盖同值状态，不构成「重复过账」，未纳入本批 CAS 改造，避免扩大改动面。

## 二、L167 销售出库/成品入库数量闭环

- `finishProductSales` 完成前强制调用新增 `validateProductSalesQuantityExact`（`MesWmProductSalesServiceImpl.java:270`，方法体 297 行）：每行「拣货明细合计」必须精确等于行数量，不等抛 `WM_PRODUCT_SALES_DETAIL_QUANTITY_MISMATCH(1_040_714_010)`，报文含行 id、拣货数量、出库数量、差额。
- `finishProductReceipt` 同法调用 `validateProductReceiptQuantityExact`（`MesWmProductReceiptServiceImpl.java:175`，方法体 194 行），不等抛 `WM_PRODUCT_RECPT_DETAIL_QUANTITY_MISMATCH(1_040_712_004)`，同样列明行与差额。
- 销售出库明细保存补两校验（`MesWmProductSalesDetailServiceImpl.java`）：
  - 父单状态仅允许 `PREPARE(0 草稿)` 或 `APPROVING(2 待拣货)`，否则 `WM_PRODUCT_SALES_STATUS_NOT_EDITABLE(1_040_714_037)`（147 行）。`CONFIRMED(1 待检测)` 及之后不可再改拣货明细。
  - 同行明细合计（排除自身）+ 本次数量 ≤ 行数量，否则 `WM_PRODUCT_SALES_DETAIL_QUANTITY_EXCEED(1_040_714_036)`（156 行）。
- `tryFinishSalesNotice`（`MesWmSalesNoticeServiceImpl.java:157`，汇总逻辑 168 行）改为按已完成出库单的**实拣明细数量**（`MesWmProductSalesDetailDO.quantity`）按通知行聚合，与通知行数量精确比对：全部相等 → FINISHED；有缺口 → 保持待出库；任一超发 → `WM_SALES_NOTICE_SHIPPED_QUANTITY_EXCEED(1_040_720_016)` 并回滚本次出库完成。
- 原 `checkProductSalesQuantity` / `checkProductReceiptQuantity` 控制器端点保留，完成路径不再依赖布尔返回值，避免「只返回 false 不落错误原因」。

## 三、L168 到货通知部分收货

- 新状态值：**6（部分收货）**，`MesOrderStatusConstants.PARTIAL_RECEIPT = 6`，枚举 `MesWmArrivalNoticeStatusEnum.PARTIAL_RECEIPT(6, "部分收货")`。
- 字典脚本：`out/overnight-work/mes-arrival-notice-partial-status.sql`，向 `system_dict_data` 插入 `dict_type=mes_wm_arrival_notice_status, value=6, label=部分收货`，幂等（`NOT EXISTS` 防重复）。已在本地库执行并复核。
- `MesWmArrivalNoticeMapper.selectByIdForUpdate`：通知行 `FOR UPDATE` 锁。
- `MesWmArrivalNoticeServiceImpl.updateArrivalNoticeReceiptProgress`（186 行）：
  1. 锁通知行；
  2. 汇总该通知下所有 `FINISHED` 收货单的明细实收量（经收货行 `arrivalNoticeLineId` 归到通知行）；
  3. 任一行累计 > 通知数量 → `WM_ARRIVAL_NOTICE_RECEIPT_QUANTITY_EXCEED(1_040_704_008)`；
  4. 全行收满 → FINISHED(4)，否则 PARTIAL_RECEIPT(6)。
  判定与置状态均在通知行锁内，两个收货单并发 finish 串行执行，不会误关/超收。
- `finishItemReceipt` 完成时调用该方法（`MesWmItemReceiptServiceImpl.java:192`），不再无条件 `finishArrivalNotice`。
- `validateArrivalNoticeReadyForReceipt`（287 行）接受 `PENDING_RECEIPT(3)` 与 `PARTIAL_RECEIPT(6)` 两态；FINISHED 后不再允许新建收货单。

## 四、测试与回归

| 套件 | 结果 |
| --- | --- |
| MES | **230 tests，F0/E0**（基线 227 + 新增 3 条并发用例） |
| ERP | **183 tests，F0/E0**（不回退） |
| AI | **125 tests，F0/E0，Skipped 85**（不回退） |

新增并发用例（长期保留）：
- `MesWmItemReceiptFinishConcurrencyTest`：两线程同时 `finishItemReceipt`，一成一败（`WM_ITEM_RECEIPT_STATUS_ERROR`），`wmTransactionService.createTransactionList` 仅调用 1 次，状态 FINISHED。
- `MesWmProductSalesFinishConcurrencyTest`：两线程同时 `finishProductSales`，一成一败（`WM_PRODUCT_SALES_CANNOT_FINISH`），出库事务只生成 1 次。
- `MesProFeedbackApproveConcurrencyTest`：两线程同时 `approveFeedback`，一成一败（`PRO_FEEDBACK_NOT_APPROVING`），物料消耗只生成 1 次。

另更新 `MesWmItemReceiptServiceImplTest`：断言通知推进改走 `updateArrivalNoticeReceiptProgress`，不再调用旧的无条件 `finishArrivalNotice`。

## 五、48083 临时实例实链验证

构建：外部副本 `E:\xm\yudao-vue-pro-l158-build`（避免占用 48082 的 jar），`mvn -pl yudao-server -am -DskipTests package` BUILD SUCCESS；48083 启动后验证，结束后已停止；48082（当前 PID 20580）全程未动。

1. 同一通知单分两批收货（真实 API 全链）：
   - 通知单 127 / 行 49，数量 10。
   - 收货单 3416 实收 4 → finish 后通知 status=**6 部分收货**；部分收货状态下成功创建第二张收货单 3417（submit/stock 均通过）。
   - 收货单 3417 实收 6 → finish 后通知 status=**4 已完成**。
2. 销售出库少拣 1 件：
   - 出库单 24，行 23 数量 10，拣货明细 9；finish 被拦，
     `1040714010`，报文「销售出库单行(23)拣货数量(9.0000)与出库数量(10.0000)不一致，差额(1.0000)」；状态保持 3（待执行出库）。
3. 同一出库单并发两次完成：
   - 出库单 25，两线程同时 finish，返回码 `[0, 1040714007]`（一成一败）；最终 status=4；
   - `mes_wm_transaction` 中 `biz_type=118, biz_id=25` 仅 **1** 条；失败单 24 为 **0** 条。

字典复核：`mes_wm_arrival_notice_status` 已含「部分收货 6」。

## 六、交付物

- 代码提交：`d9396d82`（26 个主代码/测试文件 + 1 个 SQL 脚本）
- 文档提交：本报告与 `out/overnight-work/progress-backend.md`（随后提交）
- 标准 jar：`E:\xm\yudao-vue-pro\yudao-server\target\yudao-server.jar`，396,051,583 字节，2026-12-02 19:57
- 推送：`git push myhub snapshot:main`，远端最终 HEAD 以 `git ls-remote myhub refs/heads/main` 为准；工作区干净

## 七、遗留与说明

- L166 扫描未对「无库存事务的普通状态流转」做 CAS，理由见 1.2；若主审要求全量状态机 CAS，可另开批次统一处理。
- 字典值 6 已写入本地库并落脚本；其它环境需执行同一脚本后前端才能显示「部分收货」。
- 未改租户 100 数据；本次 MES 实链使用 tenant 1 的种子数据与新建 TEST-MESFIX 单据。