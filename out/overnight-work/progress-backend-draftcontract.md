# 草稿契约补全批进度

- 开工 HEAD `fe907be2`（退款批收官；提示词预计 3e730988 之后，实际已推进到退款批最终文档提交）。
- 步骤0 盘点：ai_sale_order_draft 状态 0草稿/1已提交/2提交中；已提交正式单字段 `submitted_order_id`；归属 `getAndCheckOwner`（本人或 super_admin）。erp_sale_order 原无 AI 来源字段；submit 在 `@Transactional submitDraft` 内调用 createSaleOrder。
- 步骤1：SubmitResult 补 `orderNo`（orderId 原有）；首次与 duplicated 两路径均回填。live：draft 3 → orderId15115/orderNo XSDD20261204000004；重复同单同号 duplicated=true。
- 步骤2：GET /ai/sale-order/draft/page（沿用现有 `/ai/sale-order/draft` 前缀）；普通用户强制 user_id=登录人，super_admin 全部且 userId 可选过滤；status/createTime 过滤、创建时间倒序；响应含 id/创建时间/来源摘要/客户/总金额/行数/状态/正式单 id+单号。live：zhangwei total=3 仅本人；admin total=12；status=1 total=4。
- 步骤3：DELETE /ai/sale-order/draft/delete；仅 status=0、本人或超管；已提交返回 1040012009，他人返回 1040012007。live：自建草稿14删除成功且分页回到3；删已提交5被拒；删他人4被拒。
- 步骤4：erp_sale_order 加 ai_draft；submit 成功服务端置 true；RespVO 透出。DDL+回填 draftcontract-ai-flag.sql，回填前 AI 单 0、回填后 4（15111–15114）。live：新提交 15115 aiDraft=true；手工 15089 false；15111 true。
- 回归：ERP201、AI175、MES230、system533（基线即退款批收官：ERP201/AI175/MES230/system533），F0/E0；48088 已停止。
