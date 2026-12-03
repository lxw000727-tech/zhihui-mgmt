# 独立退款单批进度

- 开工 HEAD `3e730988`，与远端一致；基线 ERP197/AI175/MES230/system533 F0/E0。
- 步骤0 盘点：退款状态 0待退款/1成功/2失败可重试/3取消；无独立审批态（退货单先审核）。执行链：ErpSaleRefundServiceImpl.doExecuteSaleRefund → 状态条件抢占(0/2→1) → 锁退货单 FOR UPDATE → cap 校验 → createOffsetReceipt（SALE_RETURN 负数收款单）→ 审核 → 回写退货单 refundPrice / saleOut receiptPrice。已收权威=SUM(erp_sale_out.receipt_price)；已退=SUM(erp_sale_return.refund_price)。锁：退货单行 + 收款回写锁订单行；防重=updateStatusByStatusIn 条件更新。权限 erp:sale-refund:create/execute/cancel/query/update；错误码 1_020_204_000~011。
- 步骤1：erp_sale_refund 扩展 refund_type/reason/after_sale_id，return_id 可空；SQL refund-standalone.sql，备份 backup-erp-sale-refund-20261204.sql（7 行）。
- 步骤2：type2 独立创建/执行，SALE_OUT 负数收款冲抵；cap=已收(净) − 已执行退货退款 − 占用中(1+2)，type1/2 共用；type2 执行复用订单行锁+状态条件更新；重复执行返回 SALE_REFUND_ALREADY_SUCCESS 明确错误。
- 步骤3 单测：ErpSaleRefundStandaloneTest 4 条（纯type2/占用/混合/类型校验）；ERP 201 F0/E0。
- 步骤3 live（48087）：订单15089 已收1000（其中type1已退100）→ type2 300 创建/执行成功（收款单 -300，saleOut receipt 1000→700）→ 再建 type2 700 被拒 1020204002（cap600）→ 同单重复执行 1020204003；并发两次执行：1 成功 + 1 状态错误，只 1 张收款单。另 type2 50 执行成功、并发同样只出账一次。
- 步骤4：四模块回归 ERP201、AI175、MES230、system533；48087 已停止。

- 补充 live：新建 refund-only 退货单 15037 审核后，type1 退款 12.34 创建/执行 code=0，老路径全链通过。
