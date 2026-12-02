# progress-backend-mfix

- 2026-12-02 18:5x 读通 ErpSaleOut/PurchaseIn/SaleOrder/PurchaseOrder/Receipt/Payment/Invoice/Return 服务与锁、错误码、H2 测试夹具。
- 19:00 完成 L160 归属校验（出库/入库 + 退货同型扫查），新增 4 个专用错误码。
- 19:02 完成 L161 订单行锁与超量显式校验（出库/入库 create/update/delete/status）。
- 19:03 完成 L162 收付款回写前锁来源订单行，锁内 SUM 重算。
- 19:04 完成 L163 发票行/来源锁、退款单同订单校验、蓝票有红字禁作废、红票作废回滚标记。
- 19:04 修复既有 `ErpFinanceInvoiceServiceImplTest`：补 `saleOrderService`/`purchaseOrderService` mock 与 `selectByIdForUpdate` stub，ERP 恢复 168 F0/E0。
- 19:10 新增 4 个测试类 15 个用例；补 H2 财务表与 clean.sql。首轮修上下文依赖（customer/supplier/stock/admin mock）与表名单复数，全部通过。
- 19:12 ERP 全量 **183 F0/E0**。
- 19:13 system **521 / E85 / F0（DIFF=0，未改 system）**；MES **227 F0/E0**；AI **125 F0/E0**。
- 19:20 外部副本构建 server jar，BUILD SUCCESS，396 MB。
- 19:23 启动 48083，API 实测：销售订单→出库→收款→蓝票→仅退款退货→退款→红票；采购订单→入库→付款；出库/入库超限各 1 次均被专用错误码拒绝；蓝票有红字作废被拒；红票作废后蓝票可作废。
- 19:26 只读 SQL 复核计数/金额；超额请求 0 落库；停止 48083（48082 PID 13520 未动）。
- 19:27 新 jar 覆盖标准路径 `yudao-server/target/yudao-server.jar`；48082 登录探针正常。
- 19:28 提交 `dcf22390`；报告 `overnight-work/final-report-mfix.md`、进度本文件提交 `b31a64ed`。
- 19:29 `git push myhub snapshot:main` 成功；代码 `dcf22390`，远端最终 HEAD 以 `git ls-remote myhub refs/heads/main` 为准，工作区干净。