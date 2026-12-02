# 库存对账巡检批最终报告

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`
- 实际基线 HEAD：`be6fd1b6`（平台薪酬批 E 已完成并推送；提示词写的 373e505d 是 E 之前，按约定 E 之后执行，因此以实际 HEAD 为准）
- 执行日期：2026-12-03
- 验证实例：48083（已停止）；48082（PID 40860）未操作
- 铁律：巡检只读业务表，只写 `erp_stock_recon_diff`；未修改任何库存台账/流水/预占业务数据（人为验证造数已恢复）

## 一、读盘结论（口径）

### 1.1 表与字段

| 用途 | 表 | 关键字段 |
| --- | --- | --- |
| 库存台账 | `erp_stock` | `product_id`、`warehouse_id`、`count`（当前数量）、`reserved_count`（预占数量） |
| 库存事务流水 | `erp_stock_record` | `product_id`、`warehouse_id`、`count`（正数入库、负数出库）、`biz_type` |
| 销售出库 | `erp_sale_out` / `erp_sale_out_items` | 父单 `status`；明细 `product_id`、`warehouse_id`、`count` |
| 发运单 | `erp_sale_shipment` | 代码注释明确「不记库存账、不触碰 updateStockCountReserved」，不参与预占核对 |

### 1.2 数量对账口径

- 台账值：`erp_stock.count`。
- 计算值：同一 `product_id + warehouse_id` 下 `SUM(erp_stock_record.count)`。
- 符号：`ErpStockRecordDO.count` 源码注释与 `createStockRecord` 一致——**正数入库、负数出库**，直接求和即净变动。
- 差异 = 台账值 − 流水累计；非 0 落差异记录。

### 1.3 预占对账口径

- 台账值：`erp_stock.reserved_count`。
- 计算值：未完成销售出库单明细 `SUM(count)`，按 `product_id + warehouse_id` 聚合。
- **未完成状态集合：`{10 未审核}`**（`ErpAuditStatus.PROCESS`）。ERP 仅在销售出库创建时预占、审核通过时释放；`ErpSaleShipmentServiceImpl` 注释明确发运单不触碰预占，故不纳入。
- 差异 = 台账预占 − 未完成出库明细合计；非 0 落差异记录。

## 二、实现

### 2.1 差异记录表

- 表名：`erp_stock_recon_diff`
- 建表 SQL：`out/overnight-work/l197-stock-recon-diff.sql`
- 字段：`id`、`tenant_id`、`batch_no`、`check_type`（STOCK_COUNT/RESERVED_COUNT）、`product_id`、`warehouse_id`、`ledger_value`、`calculated_value`、`diff_value`、`check_time`、`remark`、BaseDO 审计字段。
- 唯一键：`(tenant_id,batch_no,check_type,product_id,warehouse_id)`，同一批次重复执行不会堆重复记录。
- 只写该表，不写任何业务库存表。

### 2.2 服务

`ErpStockReconServiceImpl.java`：

- `runOnce()`/`run(batchNo)`：`TenantService.getTenantListByStatus(ENABLE)` 取启用租户，逐个 `TenantUtils.execute`；
- `reconcileTenant`（90 行）：加载台账、流水累计、未完成出库占用，三者 key 并集逐条核对两项；
- `insertIfDiff`（135 行）：差异写表 + 结构化 `log.warn`（batch/tenant/type/product/warehouse/ledger/calculated/diff）；
- 单租户异常：`try/catch` 记录 `log.error` 与 `failedTenantIds`，继续下一租户。

### 2.3 调度与手动触发

- 项目**未集成 Xxl-Job**（全仓无 xxl-job 依赖/配置），使用 Spring `@Scheduled`：
  - `ErpStockReconJob.java:24`，cron 默认 `0 30 2 * * ?`（每天 02:30），配置项 `yudao.erp.stock-recon.cron`；
  - `yudao.erp.stock-recon.enable=false` 可关闭。
- 手动触发：`POST /erp/stock-recon/run`（`erp:stock:query`），返回批次/租户数/核对条数/差异条数/失败租户。
- 差异查询：`GET /erp/stock-recon/page?batchNo=...`（`erp:stock:query`）。

## 三、验证（48083）

### 3.1 正常数据零差异

`POST /erp/stock-recon/run`：`tenantCount=4`、`checkedCount=44`、`diffCount=0`、`failedTenantIds=[]`。
差异表零行。

### 3.2 人为造差异并检出

- 选取 tenant 1 台账：`product_id=7217, warehouse_id=8010`，原 `count=5282`，临时改为 **5283**。
- 手动巡检：`diffCount=1`；差异记录：

| tenant | batch | type | product | warehouse | ledger | calculated | diff |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | 20261203012637781 | STOCK_COUNT | 7217 | 8010 | 5283 | 5282 | 1 |

- 页面接口按批次查询返回该条记录，字段完整。
- 已恢复台账 `count=5282`。

### 3.3 恢复后 + 幂等

恢复后连续跑两次：

- `20261203012653047`：`checked=44, diff=0`
- `20261203012653117`：`checked=44, diff=0`

结论一致、无新增记录；历史差异记录保留在旧批次，按批次可区分，不重复堆积。

### 3.4 租户隔离与失败不中断

- 4 个启用租户均被逐租户巡检；差异记录 `tenant_id` 正确标识租户。
- 本批差异表仅 1 条记录，`tenant_id=1`；**tenant 100 零写入**。
- 单租户失败不中断：`ErpStockReconServiceTest` 构造 tenant1 抛异常、tenant2 正常，汇总 `failedTenantIds=[1]`，tenant2 继续完成。

## 四、测试与交付

| 套件 | 结果 |
| --- | --- |
| ERP | **186 tests，F0/E0**（基线 183 + 对账单测 3） |
| AI | **141 tests，F0/E0**（基线 141） |
| MES | **230 tests，F0/E0**（基线 230） |
| system | **526 tests，E85/F0/S8**（平台批 E 后基线；E85 恒等，DIFF=0） |

- 新增单测：`ErpStockReconServiceTest` 3 条（零差异、差异落库、单租户失败继续）。
- 标准 jar：`E:\xm\yudao-vue-pro\yudao-server\target\yudao-server.jar`，396,078,344 字节，2026-12-03 01:27
- 48083 已停止；48082 未操作；tenant 100 未写任何数据
- 验证造数已恢复；差异表保留 1 条 tenant1 历史验证记录（batch 20261203012637781），未删除
- 提交推送后新 HEAD 以 `git ls-remote myhub refs/heads/main` 为准

## 五、逐文件改动

- 新增 `dal/dataobject/stock/ErpStockReconDiffDO.java`
- 新增 `dal/mysql/stock/ErpStockReconDiffMapper.java`
- 新增 `controller/admin/stock/vo/recon/ErpStockReconDiffPageReqVO.java`
- 新增 `controller/admin/stock/ErpStockReconController.java`
- 新增 `service/stock/ErpStockReconService.java`
- 新增 `service/stock/ErpStockReconServiceImpl.java`
- 新增 `job/stock/ErpStockReconJob.java`
- 修改 `ErpStockRecordMapper.java`（产品+仓库流水累计）
- 修改 `ErpSaleOutMapper.java`（按状态查未完成出库）
- 修改 `ErpSaleOutItemMapper.java`（产品+仓库占用累计）
- 新增 `ErpStockReconServiceTest.java`
- 新增 `out/overnight-work/l197-stock-recon-diff.sql`

## 六、说明

- 巡检只告警不改数，符合铁律；发现差异由人工在 ERP 库存界面处理。
- 调度用 Spring 定时而非 Xxl-Job：项目未集成 Xxl-Job，引入新调度框架超出本批范围。
- 差异表按 `tenant_id` 由租户拦截器自动写入；查询接口自动限定当前租户。