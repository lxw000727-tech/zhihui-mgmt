# 字段级隔离设计（阶段 1 盘点）

版本：2026-12-03。范围：阶段 2/3 施工图；清单之外字段本任务不施工。

## 一、统一口径

- 默认脱敏：无权角色在 JSON 列表中看到 `"***"`，导出 Excel 中该单元格为空（字段缺失）。
- 有权角色：明文。
- 判断依据：当前登录账号的**角色编码**（`PermissionApi.hasAnyRoles`），不通过 `role_menu` 授权实现。
- 列表、详情、导出共用同一套 `@SensitiveAmount` 注解与 `SensitiveAmountSerializer` / `SensitiveFieldMasker`。
- 角色编码均已在租户 1 `system_role` 核实存在：super_admin、gm、hr_staff、fin_manager、fin_cashier、fin_accountant、fin_cost、pur_manager、pur_staff、sale_manager、sale_staff、sale_clerk。

## 二、薪酬金额类（高）

| 字段 | 接口/VO | 表.列 | 可见角色 | 不可见处理 |
| --- | --- | --- | --- | --- |
| baseSalary | GET /system/hr-payroll/page → HrPayrollPageRespVO | hr_payroll.base_salary | super_admin、gm、hr_staff、fin_manager、fin_cashier | `"***"`/导出空 |
| postAllowance | 同上 | hr_payroll.post_allowance | 同上 | 同上 |
| overtimePay | 同上 | hr_payroll.overtime_pay | 同上 | 同上 |
| attendanceDeduction | 同上 | hr_payroll.attendance_deduction | 同上 | 同上 |
| grossSalary | 同上 | hr_payroll.gross_salary | 同上 | 同上 |
| socialInsurance | 同上 | hr_payroll.social_insurance | 同上 | 同上 |
| incomeTax | 同上 | hr_payroll.income_tax | 同上 | 同上 |
| netSalary | 同上 | hr_payroll.net_salary | 同上 | 同上 |

说明：薪酬模块当前只有分页接口，无独立详情/导出接口；分页 VO 同时承担列表口径。

## 三、采购成本价类（高）

| 字段 | 接口/VO | 表.列 | 可见角色 | 不可见处理 |
| --- | --- | --- | --- | --- |
| totalProductPrice | GET /erp/purchase-order/page、/get → ErpPurchaseOrderRespVO | erp_purchase_order.total_product_price | super_admin、gm、pur_manager、pur_staff、fin_manager、fin_accountant、fin_cost | `"***"`/导出空 |
| totalTaxPrice | 同上 | erp_purchase_order.total_tax_price | 同上 | 同上 |
| totalPrice | 同上 | erp_purchase_order.total_price | 同上 | 同上 |
| discountPrice | 同上 | erp_purchase_order.discount_price | 同上 | 同上 |
| depositPrice | 同上 | erp_purchase_order.deposit_price | 同上 | 同上 |
| productPrice | 同上 Item | erp_purchase_order_items.product_price | 同上 | 同上 |
| taxPrice | 同上 Item | erp_purchase_order_items.tax_price | 同上 | 同上 |

## 四、销售价格类（高）

| 字段 | 接口/VO | 表.列 | 可见角色 | 不可见处理 |
| --- | --- | --- | --- | --- |
| totalProductPrice | GET /erp/sale-order/page、/get、export-excel → ErpSaleOrderRespVO | erp_sale_order.total_product_price | super_admin、gm、sale_manager、sale_staff、sale_clerk、fin_manager、fin_accountant、fin_cost | `"***"`/导出空 |
| totalTaxPrice | 同上 | erp_sale_order.total_tax_price | 同上 | 同上 |
| totalPrice | 同上 | erp_sale_order.total_price | 同上 | 同上 |
| discountPrice | 同上 | erp_sale_order.discount_price | 同上 | 同上 |
| depositPrice | 同上 | erp_sale_order.deposit_price | 同上 | 同上 |
| productPrice | 同上 Item | erp_sale_order_items.product_price | 同上 | 同上 |
| taxPrice | 同上 Item | erp_sale_order_items.tax_price | 同上 | 同上 |

说明：仓库内未发现独立“底价/毛利/毛利率”字段；现有可隔离的价格字段为订单/明细单价与合计。毛利字段不存在，无法施工，登记为后续建字段后再纳入。

## 五、银行账户类（高，盘点但不施工）

| 字段 | 接口/VO | 表.列 | 建议可见角色 | 本批 |
| --- | --- | --- | --- | --- |
| no（账户号） | ERP 结算账户接口 → ErpAccountRespVO | erp_account.no | super_admin、gm、fin_manager、fin_cashier | 阶段 2/3 未要求，本批不施工 |
| name（开户行/账户名） | 同上 | erp_account.name | 同上 | 同上 |

## 六、总数

- 已施工字段：8（薪酬）+7（采购）+7（销售）=22 个。
- 盘点未施工：2 个银行账户字段。
- 发现但不存在：销售底价/毛利/毛利率字段（0 个）。
