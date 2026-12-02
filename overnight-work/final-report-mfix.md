# ERP 加固批 L160–L163 最终报告

- 批次：L160/L161/L162/L163（仅 ERP 模块）
- 代码提交：`dcf22390`（snapshot）
- 完成时间：2026-12-02
- 红线执行：未改任何账号密码；未删除既有业务数据；未触碰租户 100；未改 `updateStockCountReserved`、`updateSaleOrderDeliveryStatus` 方法体；新增数据均带 `TEST-MFIX`。

## 一、改动内容

### L160 明细归属校验
- 新增错误码：`SALE_OUT_ORDER_ITEM_INVALID(1_020_202_011)`、`PURCHASE_IN_ORDER_ITEM_INVALID(1_030_102_009)`、`SALE_RETURN_ORDER_ITEM_INVALID(1_020_203_019)`、`PURCHASE_RETURN_ORDER_ITEM_INVALID(1_030_103_009)`。
- 销售出库 / 采购入库 create、update：**先按全局锁序锁订单行，再**批量装载订单行 Map，校验每行 `orderItemId` 属于该订单且 `productId` 与订单行一致；越权/串单直接抛专用错误码，事务回滚不落单。
- 同一请求内重复 `orderItemId` 不拦截，由落库后的 SUM（按订单行聚合）统一参与上限校验，实现“先合并再比较”。
- 同型扫查并修复：销售退货、采购退货 create/update 在既有锁之后补做相同的归属/产品一致性校验。

### L161 销售出库 / 采购入库并发
- 销售出库 create/update/delete：锁订单 id 升序、逐订单锁全部行（更新为旧+新订单并集，删除锁原单关联订单）。
- 采购入库 create/update/delete/`updatePurchaseInStatus`：同样先锁订单全部行，再插入/写回。
- 新增显式错误码：`SALE_ORDER_ITEM_OUT_EXCEED(1_020_201_014)`、`PURCHASE_ORDER_ITEM_IN_EXCEED(1_030_101_012)`，报文含上限/已发生量/本次变动/剩余量；原有写回守卫保留兜底。
- 未改 `updateStockCountReserved`、`updateSaleOrderDeliveryStatus` 方法体。

### L162 收款 / 付款聚合回写
- `ErpFinanceReceiptServiceImpl.updateSalePrice`、`ErpFinancePaymentServiceImpl.updatePurchasePrice`：先解析来源订单集合并去重（销售出库/退货、采购入库/退货），调用订单行锁，再在锁内 SUM 当前已落库明细并回写。
- 超收/超付沿用既有专用错误码：`SALE_OUT_FAIL_RECEIPT_PRICE_EXCEED(1_020_202_007)`、`PURCHASE_IN_FAIL_PAYMENT_PRICE_EXCEED(1_030_102_007)`；退货单原有 `lockSaleReturnForUpdate` 行为保留。

### L163 发票开票 / 红冲 / 作废
- 蓝票：`fillBizInfo` 后锁来源订单全部行 + 来源单据行（`erp_sale_out` / `erp_purchase_in` `FOR UPDATE`），再实时汇总累计开票额。
- 红票：`selectByIdForUpdate` 锁原蓝票；退款单必须存在、退款成功，且 `orderId` 与原蓝票一致（`INVOICE_RED_REFUND_ORDER_MISMATCH`）；随后锁来源订单/单据，再汇总已红冲余额。
- 作废：锁发票行 + 来源；蓝票存在有效红字时拒绝作废（`INVOICE_VOID_HAS_RED`）；红票作废后若该退款单已无其它有效红字，回滚红冲标记为 0。
- 新增 `ErpFinanceInvoiceMapper.selectNormalRedListByRefundId`、`ErpPurchaseInMapper.selectByIdForUpdate`。

## 二、测试结果

| 套件 | 结果 |
| --- | --- |
| ERP 全量 | **183 tests, F0/E0**（基线 168 + 新增 15） |
| system | **521 tests, E85/F0，DIFF=0**（本批未改 system；85 个 error 为基线既有的 `AdminUserServiceImplTest` 缺 `ProtectedAccountGuard` mock，非本批引入） |
| MES | **227 tests, F0/E0** |
| AI | **125 tests, F0/E0**（不低于基线 123） |

新增 15 个用例：
- `ErpSaleOutConcurrencyTest`（4）：并发超限一成一败；跨订单行；产品不一致；重复行聚合超限。
- `ErpPurchaseInConcurrencyTest`（4）：同上口径。
- `ErpFinanceReceiptPaymentConcurrencyTest`（2）：并发收款超收、并发付款超付，均一成一败且金额为成功单值。
- `ErpFinanceInvoiceConcurrencyTest`（5）：同源并发蓝票超开、同源并发红票超余额、退款单跨订单、蓝票有红字禁止作废、红票作废回滚标记。

测试夹具：H2 内存库新增 `erp_finance_receipt(_item)`、`erp_finance_payment(_item)`、`erp_finance_invoice` 表，并补 `clean.sql`；新增用例均使用 `CyclicBarrier` 双线程真实事务。

## 三、48083 端到端实测

临时实例：外部副本 `E:\xm\yudao-vue-pro-l158-build` 构建的新 jar，`--server.port=48083`；48082（PID 13520）全程未停、未重启，实测结束后 48083 已停止。

正常链与拒绝项全部通过（登录账号 `admin`，租户 1，未改密码）：

- 销售：订单 15089 → 审核 → 出库 15608 → 审核 → 收款 17041（1000）→ 审核 → 蓝票 11（1000）。
- 退款链：仅退款退货 15036 → 审核 → 退款 9（100）→ 执行成功 → 红票 12（-100）。
- 采购：订单 11065 → 审核 → 入库 13042（10）→ 审核 → 付款 16033（1000）→ 审核。
- 超额拒绝：
  - 销售出库再开 1：`1020201014`，报文“上限(10.0000)，已出(11.0000)，本次(1.0000)，剩余(0.0000)”。
  - 采购入库再开 1：`1030101012`，报文“上限(10.0000)，已入(11.0000)，本次(1.0000)，剩余(0.0000)”。
  - 蓝票有红字再作废：`1030604013`。
- 落库复核（只读查询）：
  - 销售订单 `out_count=10`、`return_count=2`；出库单 `receipt_price=1000`、作废后 `invoice_price=0`。
  - 采购订单/订单行 `in_count=10`；入库单 `payment_price=1000`、状态 20。
  - 退款单 9 `status=1`、红票作废后 `invoice_red_flag=0`。
  - 超额请求均未落库（`TEST-MFIX sale out over` / `purchase in over` 计数为 0）。
- 测试数据均带 `TEST-MFIX` 且按红线保留，未删除。

## 四、交付物

- 标准 jar：`E:\xm\yudao-vue-pro\yudao-server\target\yudao-server.jar`，396,036,532 字节，2026-12-02 19:27。
- 外部构建副本仅用于避开 48082 的 jar 占用；构建日志 `/tmp/mfix-build.log`（BUILD SUCCESS）。
- 远端：`myhub`（`ssh://git@ssh.github.com:443/lxw000727-tech/tuopu.git`）的 `main`。
- 推送：`f95f4cff..b31a64ed  snapshot -> main`，推送后远端 HEAD = `4baf45b66eaaf92510375acb578c573aa9f9c015`（代码 `dcf22390` + 报告 `b31a64ed` + 回填 `4baf45b6`）。
- 工作区：`git status` 干净。

## 五、遗留说明

- system 的 85 个基线 error 与 L160–L163 无关（本批零 system 改动），未在本批修，避免越界改模块。
- 48082 当前进程仍运行旧 jar（内存态），标准路径 jar 已替换为新包；48082 未做任何操作。