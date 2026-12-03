# 独立退款单批最终报告

- 开工 HEAD：`3e730988`；本批代码 HEAD：`a5f5607d`（报告提交后以 `git ls-remote myhub refs/heads/main` 为准）
- 验证实例：**48087**（已停止）；48082 未动；租户 1 实测；租户 100 未写。
- 基线：ERP 197 / AI 175 / MES 230 / system 533，F0/E0。

## 步骤 0：现状盘点

- 退款状态：0 待退款、1 成功、2 失败可重试、3 取消；退款无独立审批态（其退货单先审核）。
- 执行链：`ErpSaleRefundServiceImpl.doExecuteSaleRefund` → 状态条件抢占(0/2→1) → 锁退货单 FOR UPDATE → cap 校验 → `createOffsetReceipt` 生成 SALE_RETURN 负数收款单并审核 → 回写退货单 refundPrice / saleOut receiptPrice。
- 已收权威口径：`calculateOrderReceivedAmount` = `SUM(erp_sale_out.receipt_price)`；已退 = `SUM(erp_sale_return.refund_price)`。
- 锁/防重：退货单行锁 + 收款回写锁订单行；`updateStatusByStatusIn` 状态条件更新；重复执行抛已成功/状态错误。
- 权限：`erp:sale-refund:create/execute/cancel/query/update`；错误码 1_020_204_000~011。
- 可行性：单表扩展可行；returnId 耦合集中在创建/执行校验，已分支处理。

## 步骤 1：数据模型

- DDL `out/overnight-work/refund-standalone.sql`：`return_id` 可空；新增 `refund_type`（1/2，默认1）、`reason`、`after_sale_id`；存量回填 1。
- 备份 `out/overnight-work/backup-erp-sale-refund-20261204.sql`（改前 7 行）。
- 应用层：type1 returnId 必填；type2 returnId 必须为空、orderId/reason 必填。

## 步骤 2：服务与接口

- 创建 `createSaleRefund` 按 `refundType` 分支；type1 原路径零变化；type2 独立创建。
- type2 执行：复用订单行锁 → `calculateStandaloneCap` → SALE_OUT 负数冲抵收款单 → 审核；不改退货单。
- cap：type2 = 订单已收(净) − 已执行退货退款 − 占用中(type1+2)；type1 退货退款在订单有实收时再取 min(数量cap, 现金cap)；无实收历史数据保持原数量口径。
- 已执行 type2 通过负数 SALE_OUT 收款净额体现，不重复扣减；避免双计。
- 幂等：重复执行返回 `SALE_REFUND_ALREADY_SUCCESS`（明确错误），并发状态条件更新只出账一次。
- 错误码：`SALE_REFUND_TYPE_INVALID`(1_020_204_012)、`RETURN_REQUIRED`(013)、`STANDALONE_RETURN_FORBIDDEN`(014)、`ORDER_REQUIRED`(015)、`REASON_REQUIRED`(016)、`NO_SALE_OUT`(017)；超限复用 `SALE_REFUND_EXCEED_CAP`(002)。
- 权限复用现有，无新增 role_menu。

## 步骤 3：测试与 live

- 单测 `ErpSaleRefundStandaloneTest` 4 条：纯 type2、占用中、混合 type1+type2、类型组合校验；ERP 全量 **201 F0/E0**。
- live（48087，订单 15089）：
  - 原已收 1000，已有 type1 已退 100；
  - type2 独立退款 300：创建/执行 `code=0`，生成负数收款单 -300，saleOut receipt 1000→700；
  - 再建 type2 700：`code=1020204002` 超上限（cap=600）；
  - 同单重复执行：`code=1020204003` 已执行；
  - 并发两次执行：1 次成功 + 1 次状态错误，只生成 1 张收款单；
  - 另 type2 50 执行成功，并发同样只出账一次。
- 老退货退款 live：新建 refund-only 退货单 15037（订单 15089）→ 审核 → type1 退款 12.34 创建/执行 `code=0`；ERP 201 全绿，原路径回归无损。
- type1 传空 returnId / type2 传 returnId / type2 无原因：单测拒绝，错误码对应 013/014/016。

## 步骤 4：回归

| 套件 | 开工基线 | 收尾 | 增量 |
| --- | --- | --- | --- |
| ERP | 197 | **201** F0/E0 | +4（独立退款单测） |
| AI | 175 | **175** F0/E0/S85 | 0 |
| MES | 230 | **230** F0/E0 | 0 |
| system | 533 | **533** F0/E0/S8 | 0 |

## 交付

- DDL/备份：`refund-standalone.sql`、`backup-erp-sale-refund-20261204.sql`
- 代码：`ErpSaleRefundDO`、`ErpSaleRefundSaveReqVO/RespVO/PageReqVO`、`ErpSaleRefundMapper`、`ErpSaleRefundServiceImpl`、`ErrorCodeConstants`
- 测试：`ErpSaleRefundStandaloneTest`；H2 schema 补 refund_type/reason/after_sale_id
- jar：`yudao-server/target/yudao-server.jar`，396,177,290 字节，SHA-256 `0f136aa23cd9796d91a639e701682f210e748a81c4f9c1dbedd94e93fbcd6eda`
- 48087 已停止；48082 未动；租户 100 未写。

## 遗留

- type2 执行必须存在销售出库单（走 SALE_OUT 负数冲抵）；无出库单订单（如纯预收）暂不能独立退款，报 `SALE_REFUND_NO_SALE_OUT`，需后续补“无出库单”资金出口。
- 退货退款（type1 goods）在无实收历史数据时仍按 MES 数量口径，不叠加现金 cap；有实收时已叠加。
- 不新增退款审批状态，沿用现有 0/1/2/3。
