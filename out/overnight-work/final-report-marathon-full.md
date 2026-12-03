# 权限深化 + 业务闭环补齐（合并马拉松）总报告

- 开工 HEAD：`8df564a1`；本批代码 HEAD：`c87e2a7e`（报告提交后以 `git ls-remote myhub refs/heads/main` 为准）
- 验证实例：48085（已停止）；48082 未重启；全部实测租户 1，未写租户 100。
- 七批链结论：platfix / 对账巡检 / AI 评测 / DFA+双路 / BGE-M3 门槛 / 起草办单 / 尾巴小修 均已收官；其中第二阶段双路与起草办单后由独立批补做。

## 阶段结论

| 阶段 | 结论 | 提交 |
| --- | --- | --- |
| 0 基线 | 完成 | 数据变更，无代码提交 |
| 1 字段盘点 | 完成 | `f8a80013` |
| 2 薪酬隔离+L200 | 完成 | `726599a2` |
| 3 价格隔离 | 完成 | `39eede94` |
| 4 AI 工具部门范围 | 完成 | `631ddfc9`、`1512f30e`、`c87e2a7e` |
| 5 对账处置流 | 完成 | `d7ca3100` |
| 6 缺口核查 | 完成（只读） | 本报告/进度 |
| 7 采购在途 | **验证并关闭**（已有完整实现） | 无代码 |
| 8 独立退款 | **跳过**（40 分钟未完成安全实现） | 无 |
| 9 售后索赔 | 完成 | `d7e37c7c` |
| 10 收尾 | 完成（回归+报告；85E=0） | 本报告 |

## 阶段 0：基线 + 默认模型

- 四模块实测基线：ERP 195 / AI 169 / MES 230 / system 528，F0/E0/S85/8。
- 默认 CHAT 模型读取点 6 处：`AiChatConversationServiceImpl:60`、`AiMindMapServiceImpl:130`、`AiWriteServiceImpl:113`、`AiSaleOrderDraftService:134`、`AiModelService:65`、`AiModelServiceImpl:101`。
- 处置：`ai_model` id=6 `sort=0`，默认选择变为 id=6（deepseek-v4.1-flash）；id=4 保留、未改标识、未删行，标记为不可用/不可作回滚材料。备份：`out/overnight-work/backup-ai-model-marathon-20261203.sql`。
- 实测：无会话起草 `code=0`（draft id=3）；有会话问答 `code=0`；AI 测试不回退。

## 阶段 1：字段级隔离设计

- 文档：`docs/field-level-isolation-design.md`
- 施工字段 22 个：薪酬 8、采购 7、销售 7；银行账户 2 个盘点未施工；未发现底价/毛利字段。

## 阶段 2：薪酬字段隔离 + L200 软删复活

- 机制：`@SensitiveAmount` + `SensitiveAmountSerializer`（JSON）/`SensitiveFieldMasker`（Excel）统一处理，不逐接口 if。
- 薪酬 8 字段：baseSalary/postAllowance/overtimePay/attendanceDeduction/grossSalary/socialInsurance/incomeTax/netSalary；可见角色 super_admin/gm/hr_staff/fin_manager/fin_cashier；无权输出 `"***"`。
- L200：`HrPayrollMapper.selectByMonthAndUserIncludingDeleted` + `reviveDeletedDraft`；生成改 upsert，软删草稿复活（保留主键、刷新金额），已提交/发放拒绝复活，有效行幂等跳过，DuplicateKey 重查分流。
- 单测：`HrPayrollServiceTest` 8 条（复活/拒绝/幂等）+ `SensitiveAmountSerializerTest` 2 条。
- 实测（48085）：hr_staff 9531、fin_manager 9526、fin_cashier 9530 看明文；sale_staff 9506、sys_admin 9532 无 payroll 查询权限返回 403。

## 阶段 3：价格类字段隔离

- 采购 7 字段：订单 totalProductPrice/totalTaxPrice/totalPrice/discountPrice/depositPrice + 明细 productPrice/taxPrice；可见 pur_manager/pur_staff/fin_manager/fin_accountant/fin_cost/super_admin/gm。
- 销售 7 字段同结构；可见 sale_manager/sale_staff/sale_clerk/fin_manager/fin_accountant/fin_cost/super_admin/gm。
- 列表/详情共用 RespVO 序列化；导出 `SensitiveFieldMasker.mask` 同口径。
- 实测：admin 销售单 15111 明文 total=1200/单价=100；pur_staff 查采购单因部门数据范围为空；非授权角色 403。掩码路径由单测覆盖（当前租户没有“有查询权限但不在价格白名单”的角色，无法 live 构造且禁止改授权）。

## 阶段 4：AI 工具部门数据范围

- `ToolDataScopeUtils`：本人部门 + 全部下级；super_admin/gm 全范围；无登录/无部门返回空集。
- 五工具（销售/采购/库存/工单/IQC）SQL 追加 `dept_id IN (?,...)`；为空追加 `1=0`；全范围不加条件。
- 实测：zhangwei（大客户组 20004）销售工具 1 张；zhaopeng（销售部 20003，含下级）2 张；admin 全范围 37 张，与 dept 分布一致。
- 单测：`ToolDataScopeUtilsTest` 3 条。

## 阶段 5：对账差异处置流

- DDL：status（0待处理/1已确认/2已忽略）、handler_id、handle_time、handle_remark；SQL `out/overnight-work/marathon-recon-disposition.sql`，备份 `backup-erp-stock-recon-diff-stage5.sql`。
- 接口：`PUT /erp/stock-recon/disposition`（`erp:stock:query`）；仅待处理可流转；只改差异表。
- 实测：差异 id=2 待处理→已确认，id=3 待处理→已忽略；已处置再处置返回 `1030606001`；审计 `ERP_STOCK_RECON_DISPOSE` tenant=1。
- 单测：`ErpStockReconDispositionTest` 2 条。

## 阶段 6：缺口核查（只读）

1. 在途：已有实现。`ErpStockController:109-117` 返回 transitCount，`:123` `GET /erp/stock/transit-detail`；`ErpPurchaseOrderServiceImpl:381` 按已审核订单 SUM(count-in_count) 并负数截 0；MRP `loadTransitMap` 已纳入采购在途。
2. 退款：仍强依赖退货单。`ErpSaleRefundSaveReqVO.returnId @NotNull`；`ErpSaleRefundServiceImpl:108` 锁 saleReturn 并校验；无独立无退货退款入口。
3. 售后：此前只有退货/退款单，无独立售后记录载体。

## 阶段 7：采购在途（验证并关闭）

- 已有实现，不重复造轮子。实测（48085）：产品 7218 `transitCount=395`；`transit-detail` 8 行合计 395（300+40+40+2+5+3+1+4），与 `count-inCount` 口径一致。
- 已有 `ErpPurchaseTransitAggregationTest` 覆盖：未审核不计入、全入/超入归零、NULL 按 0、产品过滤。
- MRP 已使用在途，不重复改造；库存查询仅展示，不参与可用量。

## 阶段 8：独立退款（跳过）

- 跳过原因：现有退款强依赖退货单，独立退款需新表、状态机、账户回写与“退货退款 + 独立退款”合计上限的锁口径合并；40 分钟内未完成安全实现，未写代码。
- 缺什么才算验收：独立退款单表/服务/接口；cap = 订单已收 − 已退（含退货退款+独立退款）；执行复用账户锁；重复执行幂等；超限错误码；与退货退款并存测试。
- 建议后续单独批次实施，阶段9 不依赖本阶段。

## 阶段 9：售后索赔记录

- 表 `erp_sale_after_sale`（SQL：`out/overnight-work/marathon-sale-after-sale.sql`）：订单、客户、类型、描述、状态、结果、关联单号。
- 接口：`POST /erp/sale-after-sale/create`、`GET /page`、`PUT /update-status`；权限用已有 `erp:sale-order:update/query`。
- 状态机：0待处理→1处理中→2已关闭；关闭/跨级拒绝。
- 实测：订单 15111 建质量索赔 id=1 → 处理中 → 已关闭；关闭后再流转 `1030607001`；page 按订单可查。
- 边界：只记录，不触发库存/资金；关联单号为文本引用。

## 阶段 10：收尾

### 10.1 建议级台账

| 项 | 判定 | 证据/处置 |
| --- | --- | --- |
| MES 历史 status=2 工单在 AI 显示“审批中” | 属实，非小修 | `final-report-aifix2.md` 风险提示；需统一 MES 枚举/存量数据，待主审 |
| 知识库全量重嵌同步执行 | 属实，非小修 | `final-report-dualimpl.md` 遗留；大知识库异步化属功能开发，记录 |
| 下载接口 `@PermitAll` | 属实，涉授权/上线策略 | `final-report-smalltail.md`/L199 遗留；待主审 |
| client 模式空目录风险 | 已修复 | 本批 `14747e6b` 后端安全默认 attachment |

### 10.2 85 error

- system 85 error 已在七批尾巴批清零；本批基线 E=0，无剩余指纹，续清完成。

### 10.3 全量回归

| 套件 | 开工基线 | 收尾 | 增量 |
| --- | --- | --- | --- |
| ERP | 195 | **197** F0/E0 | +2（对账处置单测） |
| AI | 169 | **172** F0/E0/S85 | +3（部门范围单测） |
| MES | 230 | **230** F0/E0 | 0 |
| system | 528 | **533** F0/E0/S8 | +5（薪酬/序列化单测），E 恒 0 |

## 新增/变更接口清单

| 方法 | 路径 | 权限 | 口径 |
| --- | --- | --- | --- |
| PUT | `/erp/stock-recon/disposition` | `erp:stock:query` | 差异处置，仅待处理可流转，只改差异表 |
| POST | `/erp/sale-after-sale/create` | `erp:sale-order:update` | 售后记录创建，只记录 |
| GET | `/erp/sale-after-sale/page` | `erp:sale-order:query` | 按订单/客户/状态查 |
| PUT | `/erp/sale-after-sale/update-status` | `erp:sale-order:update` | 待处理→处理中→已关闭 |
| GET | `/erp/stock/transit-detail`（既有） | `erp:stock:query` | 采购在途明细，本批验证关闭 |

## 跳过与未完成清单

| 阶段 | 原因 | 缺什么才算验收 | 建议 |
| --- | --- | --- | --- |
| 8 独立退款 | 40 分钟未完成安全实现 | 独立退款表/状态机/账户锁/cap 合并/幂等/超限测试 | 单独批次实施；阶段9 不依赖 |
| 阶段3 live 掩码 | 租户1无“有查询权限但不在价格白名单”的角色，禁止改授权 | 构造该角色组合后实测 `"***"` | 主审授权后补一条 live |
| 阶段2 live 掩码 | 同上；payroll 查询仅 hr/fin 角色 | 构造有查询但不在白名单角色 | 主审授权后补 |

## 交付

- 设计：`docs/field-level-isolation-design.md`
- SQL：`marathon-recon-disposition.sql`、`marathon-sale-after-sale.sql`、`ai-sale-order-draft.sql`（前批）
- 备份：`backup-ai-model-marathon-20261203.sql`、`backup-erp-stock-recon-diff-stage5.sql`
- 标准 jar：`yudao-server/target/yudao-server.jar`，396,167,269 字节，SHA-256 `43dd7ec47fc6a9f22615b679107bd1bf3bd9e9530df8886796d5b1ff5af73f5d`
- 48085 已停止；48082 未重启；工作区提交后干净。
