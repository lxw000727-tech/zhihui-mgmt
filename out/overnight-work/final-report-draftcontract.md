# 草稿契约补全批最终报告

- 开工 HEAD：`fe907be2`（退款批最终文档提交；提示词基线 3e730988 之后）
- 本批代码 HEAD：`ec64d719`（报告提交后以 `git ls-remote myhub refs/heads/main` 为准）
- 验证实例：**48088**（已停止）；48082 未动；租户 1；未写租户 100。

## 步骤 0：现状盘点

- `ai_sale_order_draft.status`：0 草稿、1 已提交、2 提交中；正式单标识字段 `submitted_order_id`。
- 归属校验：`AiSaleOrderDraftService.getAndCheckOwner`，本人或 `super_admin`。
- `erp_sale_order` 原无 AI 来源字段；submit 在 `@Transactional submitDraft` 内调用 `createSaleOrder`，随后 `markSubmitted`。

## 步骤 1：submit 响应补正式单号

- `SubmitResult` 新增 `orderNo`（原有 `orderId` 保留）；首次与 duplicated 两路径同一形状。
- live：draft 3 首次 `{orderId:15115, orderNo:XSDD20261204000004, duplicated:false}`；再次 `duplicated:true` 且 orderId/orderNo 一致。

## 步骤 2：草稿分页

- 接口：`GET /ai/sale-order/draft/page`（沿用现有 `/ai/sale-order/draft` 前缀，非提示词示例 `/ai/sale-order-draft`）。
- 作用域：普通用户强制 `userId=登录人`，前端 userId 不参与；`super_admin` 全部且可按 userId 过滤。
- 过滤：status、createTime 范围；按 createTime 倒序；pageNo/pageSize。
- 响应：id、createTime、sourceSummary（前100）、customerId/customerName、totalAmount（行 count×price 汇总）、itemCount、status、submittedOrderId/submittedOrderNo。
- live：zhangwei total=3（仅本人）；admin total=12；status=1 total=4；zhangwei 看不到 admin 草稿。

## 步骤 3：草稿删除

- `DELETE /ai/sale-order/draft/delete?id=`；仅未提交（status=0）；本人或 super_admin；软删。
- 错误码：`AI_DRAFT_DELETE_SUBMITTED = 1_040_012_009`。
- live：新建草稿14删除成功，分页 total 回到 3；已提交草稿5返回 `1040012009`；他人草稿4返回 `1040012007`。

## 步骤 4：正式订单 AI 来源标记

- `erp_sale_order.ai_draft` BIT 默认 0；DO/RespVO 透出。
- 置位：submit 事务内 `createSaleOrder` 成功后调用 `saleOrderService.markAiDraft(orderId)`；手工建单不置位。
- 回填 SQL：`out/overnight-work/draftcontract-ai-flag.sql`，按 `ai_sale_order_draft.submitted_order_id + status=1` 回填，幂等。
- 回填计数：前 0 → 后 4（15111/15112/15113/15114）。
- live：新提交 15115 详情 `aiDraft=true`；手工 15089 `false`；存量 15111 `true`。

## 步骤 5：回归

| 套件 | 开工基线 | 收尾 | 增量 |
| --- | --- | --- | --- |
| ERP | 201 | **201** F0/E0 | 0（含退款批 4 条） |
| AI | 175 | **175** F0/E0/S85 | 0 |
| MES | 230 | **230** F0/E0 | 0 |
| system | 533 | **533** F0/E0/S8 | 0 |

## 接口契约增补（前端对接）

| 接口/字段 | 类型 | 说明 |
| --- | --- | --- |
| GET /ai/sale-order/draft/page | pageNo/pageSize/status/userId/createTime[] | 普通用户仅本人；super_admin 可全部/按 userId |
| PageResp.id/createTime/sourceSummary/customerId/customerName/totalAmount/itemCount/status/submittedOrderId/submittedOrderNo | — | 分页字段 |
| SubmitResult.orderNo | String | 正式单号，首次/重复均返回 |
| ErpSaleOrderRespVO.aiDraft | Boolean | AI 来源；手工 false |
| DELETE /ai/sale-order/draft/delete?id | Long | 仅未提交，本人/超管 |

## 交付

- DDL/回填：`out/overnight-work/draftcontract-ai-flag.sql`
- 代码：AiSaleOrderDraftController/Service/Mapper/Page VOs；ErpSaleOrderDO/RespVO/Service/Impl
- 错误码：`AI_DRAFT_DELETE_SUBMITTED = 1_040_012_009`
- jar：`yudao-server/target/yudao-server.jar`，396,184,731 字节，SHA-256 `cd0e0695cfe70d63ee46aff900bef4a1dd8b7dca878081bc1c86541f3a69e142`
- 48088 已停止；48082 未动；租户 100 未写。

## 遗留/说明

- 分页路径沿用现有前缀 `/ai/sale-order/draft/page`（非 `/ai/sale-order-draft/page`）。
- 草稿编辑仍不落库，提交时算 diff；未新增更新接口。
- 已提交草稿的正式单号通过订单查询实时取；订单被数据权限过滤时 orderNo 可能为空（当前实测正常）。
