# 规格维护落字（台账 L209/L210，2026-12-05）

> 本文件是按主审+DS 双审定稿口径写出的**规格条文修订稿**，供主审并入规格书正本。
> 每条后附代码出处（文件路径 + 类/方法 + 当前 HEAD 行号）。本批**未改任何代码、表结构或接口**；
> 落字中发现的代码与口径差异集中列在文末「差异清单」。

---

## 一、退款双通道模型（对应规格书 §2.3 / §2.4 修订稿）

### §2.3 字段表补充（`erp_sale_refund`）

| 字段 | 类型 | 必填规则 | 语义 | 代码出处 |
| --- | --- | --- | --- | --- |
| `refund_type` | int | 必填（缺省按 1） | **1=退货退款；2=独立退款**；其它值拒绝（`SALE_REFUND_TYPE_INVALID`） | `ErpSaleRefundDO.java:70`（字段）；`ErpSaleRefundServiceImpl.java:106-109`（取值与校验） |
| `reason` | varchar | **type=2 必填**；type=1 可空 | 独立退款原因，`SALE_REFUND_REASON_REQUIRED` 拦截空值 | `ErpSaleRefundDO.java:74`；`ErpSaleRefundServiceImpl.java:168-170` |
| `after_sale_id` | bigint | 可空 | 关联售后单编号（独立退款场景的售后来源） | `ErpSaleRefundDO.java:78` |
| `return_id` | bigint | **type1 必填、type2 为空** | 退货单编号；type2 传了退货单直接拒绝（`SALE_REFUND_STANDALONE_RETURN_FORBIDDEN`）；type1 缺退货单拒绝（`SALE_REFUND_RETURN_REQUIRED`） | `ErpSaleRefundDO.java:88`；`ErpSaleRefundServiceImpl.java:114-116`（type1）、`:164-166`（type2 禁 returnId） |

### §2.4 双通道扣减模型（正文）

退款分两条**互斥**的扣减通道，**任一笔退款只能走一条通道（红线）**：

1. **type1 退货退款（唯一扣减口径：`SUM(refund_price)` 进入 cap 公式）**
   - 应退上限公式本体：`calculateCapAmount`（单条预览 / 建单 / 执行校验 / L119 列表页共用，禁止另写一套）：
     - 现金上限 = `已收 − 已执行退货退款 − 占用中(type1+type2)`，下限 0；
     - 退货退款再以 **MES 实收合格数量** 为额度基数换算，取两者较小值；
   - 执行时生成**负数冲抵收款单**并立即审核（`createFinanceReceipt` 的 `SALE_RETURN` 负数链路，创建即回写退货单 `refundPrice`）。
   - 出处：`ErpSaleRefundServiceImpl.java:560-580`（公式本体）、`:307-320`（执行与负数收款回写）。

2. **type2 独立退款（唯一扣减口径：负数收款单扣 `receipt_price`）**
   - 现金可退 = `已收(净) − 已执行退货退款 − 占用中(type1+type2)`，下限 0；
   - 执行时取订单首张销售出库单生成**负数冲抵收款单**（`receipt_price` 为负）并审核；
   - **无销售出库单时抛 `SALE_REFUND_NO_SALE_OUT`（1_020_204_017）**：纯预收退款不在本功能范围（预收无出库单，无法走该通道）。
   - 出处：`ErpSaleRefundServiceImpl.java:190-198`（`calculateStandaloneCap`）、`:204-217`（`doExecuteStandalone`，含 NO_SALE_OUT）、`:219-235`（负数收款单）。
   - 错误码：`yudao-module-erp/.../enums/ErrorCodeConstants.java:176`。

3. **共享现金上限公式（两类退款共用同一资金池）**
   - `已收 − 已执行退货退款 − 占用中`；
   - **占用中 = max(退货单 refundPrice, 未取消退款单合计)**；
   - 出处：`ErpSaleRefundServiceImpl.java:772-775`（`resolveOccupiedAmount`）、`:761-765`（`calculateOccupiedAmount`）、`:189-198` 注释口径。

4. **红线声明（写入规格并保留）**
   - 一笔退款只能走一条扣减通道：type1 只经 `SUM(refund_price)` 在 cap 公式中扣减；type2 只经负数收款单扣减 `receipt_price`；
   - 禁止任何实现让同一笔退款同时进入两条通道（禁止“退货单 refundPrice + 负数收款”双记）。

---

## 二、AI 草稿与可观测附录（新增章节稿）

### 2.1 草稿生命周期与状态枚举
- 状态：`0=草稿（可改可删）`、`2=提交中（抢占锁）`、`1=已提交（生成正式销售订单）`；
- 创建即落 `ai_draft_flag=1`，**绝不直接生成正式订单**；
- 删除仅允许 `status=0`，否则 `AI_DRAFT_DELETE_SUBMITTED`；
- 出处：`AiSaleOrderDraftService.java:88-90`（落草稿与标记）、`:117-120`（删除校验）、`:133-149`（提交与标记）。

### 2.2 提交双路径同形状（orderId / orderNo）
- 提交返回 `SubmitResult{draftId, orderId, orderNo, duplicated}`：**新提交与重复提交返回同一形状**；
- 重复提交（status=1 且已有 orderId）直接返回既有 orderId/orderNo 并置 `duplicated=true`；
- `claimSubmit` 抢占（0→2）防并发生成两张正式单，抢不到且已提交则幂等返回，否则 `AI_DRAFT_ALREADY_SUBMITTING`；
- 出处：`AiSaleOrderDraftRespVO.java:25-30`（形状）；`AiSaleOrderDraftService.java:125-149`（提交）、`:449-456`（`submitResult`）。

### 2.3 分页接口服务端作用域
- 普通用户：仅本人草稿（`selectPage(reqVO, userId)`）；
- `super_admin`：可看租户内全部（`selectPageAdmin`）；
- 作用域由**服务端**判定，不接受客户端传 userId；
- 出处：`AiSaleOrderDraftService.java:107-115`（`getDraftPage`）。

### 2.4 未提交草稿删除语义
- 只删 `status=0` 的草稿行（物理删除），并写操作日志 `AI_SALE_ORDER_DRAFT / DELETE`（含 sourceText）；
- 已提交草稿不可删，避免与正式订单追溯断链。

### 2.5 销售订单 ai_draft 标记语义
- 草稿提交生成的正式单由服务端置 AI 来源标记（`markAiDraft(orderId)`）；**手工建单不受影响**（不会被打标）；
- 出处：`AiSaleOrderDraftService.java:143-146`。

### 2.6 draftJson schema 与 sourceText 留存
- `draftJson`：`{customerName, items:[{productName, count, price}], remark}`（模型严格只输出 JSON，`temperature=0`，缺失字段空串/0，不编造）；
- `sourceText`：用户原话全文原样留存，起草与删除均写入操作日志（便于审计复盘）；
- 出处：`AiSaleOrderDraftService.java:157-175`（抽取 prompt 与 schema）、`:88-93`（sourceText 落库与审计）、`:121`（删除审计）。

### 2.7 按日聚合接口指标定义
- 接口：`GET /admin-api/ai/audit/daily-stats?startDate&endDate`（`ai:audit:query`）；
- 指标：`date`、`totalCalls`、`distinctUsers`、`refusedCount`（`AI_BIZ_DENY` + `AI_SENSITIVE_REFUSAL`）、`auditTypeCounts`（按 audit_type 分组计数）；
- **`unsupportedMetrics` 如实声明**：审计表无 `tool_name`/截断/迭代上限/配额拒绝字段，这些指标不编造，列入 unsupportedMetrics 返回；
- 权限：`ai:audit:query` **仅 super_admin**；
- 范围：仅当前租户（`TenantContextHolder` 必填），单次查询区间 ≤ 92 天（`AUDIT_DATE_RANGE_INVALID`）；
- 出处：`AiAuditController.java:30-38`（接口与权限）；`AiAuditDailyStatsService.java:26-49`（SQL 口径）、`AiAuditDailyStatsRespVO.java:19-27`（字段与 unsupportedMetrics 注释）；`AiAuditController.java:32`。

### 2.8 L205 触发条件（按工具下钻）
- 现状：`ai_query_audit` **无 `tool_name` 列**，无法按工具下钻；因此按日聚合的“按工具计数”固定为空并列入 unsupportedMetrics；
- 触发条件：当业务需要“按工具下钻”时，新增 `tool_name` 列（并同步写入路径 `AiToolCallAuditService` 已记录 tool_name 的另一张表口径）；
- **历史数据不回填**：新增列只对新数据生效，历史行保持空值，不做回溯刷数；
- 出处：`AiAuditDailyStatsService.java:17-20`（注释口径）、`AiToolCallAuditService.java:26`（另一表已含 tool_name）。

---

## 三、差异清单（代码与定稿口径不一致处，本批只记录不修）

| # | 差异 | 位置 | 影响 | 处置建议 |
| --- | --- | --- | --- | --- |
| 1 | type1 建单时 `setRefundType(1)` 硬编码（入参已校验为 1），type2 由独立方法处理；口径一致但写法上不是同一赋值点 | `ErpSaleRefundServiceImpl.java:143-147` | 无功能影响 | 后续重构可统一取值来源 |
| 2 | `calculateCapAmount` 对“退货退款”以 MES 实收合格数量换算额度，规格 §2.4 只写了 `SUM(refund_price)` 通道；两者是“上限”与“扣减”两个层面，需要在正文明示区分 | `ErpSaleRefundServiceImpl.java:580-600` | 规格表述可能被误读为双重扣减 | 并入规格时补一句“数量换算是上限基数，不是第二条扣减通道” |
| 3 | 按日聚合 `refusedCount` 仅统计 `AI_BIZ_DENY` + `AI_SENSITIVE_REFUSAL`，不含工具调用拒绝 | `AiAuditDailyStatsService.java:36-39` | 口径需在规格中写明 | 已在 §2.7 注明 |

---

## 四、自核记录
- 上述每条出处均在当前 HEAD 用 grep/read 逐条核对；未改任何代码/表结构/接口。
- 差异 3 条均为“表述层”差异，无功能性不一致。