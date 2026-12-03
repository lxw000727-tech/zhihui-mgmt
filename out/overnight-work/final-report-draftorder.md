# AI 起草办单试点批最终报告（后端部分，护栏已落地版·重跑）

- 开工 HEAD：`884b5fbf`（L199 收尾）
- 本批提交：`eaeb543c`（步骤1/2）、`f7587ffc`（沿用会话模型）、`e494846f`（默认无优惠修正）、`14747e6b`（L199 空目录默认）、`7f222837`（mode 仅超管）、报告提交见文末
- 验证实例：**48085**（已停止）；48082 未重启；租户 1；未写租户 100。
- 测试基线：ERP 195、AI 164、MES 230、system 528（F0/E0）。

## 一、步骤 0：护栏核验 + 三项补测

### 1.1 护栏仍在

- `AiGuardrailProperties.java:21/24/27/30`：`maxToolRounds=5`、`maxToolRows=50`、`maxToolChars=12000`、`dailyQuota=200`。
- `AiToolCallGuard.java:54` `wrapAll`、`:107` `TOOL_CALL_LIMIT` 仍在；`application.yaml:215` 护栏配置块仍在。
- 起草链路实测正常问答（48085）：“目前销售订单状态分布”→“已审核 12 单、未审核 24 单、合计 36 单”，`code=0`，护栏未误伤。

### 1.2 默认 50 行截断补测（关项）

- 造数：tenant1 补 20 张 `TEST-AIDRAFT-*` 销售订单，销售订单总数 **36→56**；验证后删除测试单，恢复 36 张。
- 真实工具 `ErpSaleOrderQueryToolFunction`（limit=50）+ 默认 `max-tool-rows=50`，结果：
  - `total=56`
  - 返回 `orders` **50 行**
  - `truncated=true`，`truncatedNote="已截断，共 56 行，返回前 50 行"`
- 结论：默认 50 行截断行为实测通过，护栏二遗留关项；未用调低配置冒充。

### 1.3 L199 遗留补测（关项）

- 业务角色 zhangwei(9506, sale_staff)：
  - `POST /infra/file/create` → `code=0`，返回文件 id 2339；
  - `GET /infra/file/presigned-url?name=l199.png&directory=avatar` → `code=0`，返回上传签名 URL（临时 master=28 MinIO，测后恢复 master=4）。
- 三个独立权限串分别生效：upload 成功（前批已证）、presigned-url 成功、create 成功，互不共用。
- 前端盘点：`UploadFile/UploadImg/UploadImgs` 的 `directory` 默认 undefined，`useUpload` 在 client 模式会以空目录调用 presigned-url；确认存在该回归风险。
- 修复：后端在目录为空时使用白名单内安全默认 `attachment`（配置 `yudao.file.presigned.default-directory`），仍走白名单与规范化校验并打日志。实测空目录返回 `attachment/20261203/l199.png`，`code=0`；非白名单/../仍拒绝。

### 1.4 双路 `mode` 诊断参数定性 + 小修

- 现状：`GET /ai/knowledge/segment/search?mode=vector|keyword|fused`，客户端可控，会改变走的召回路径（但仍经过 rerank，只读、无写操作）。
- 接口本身要求 `ai:knowledge:query`；租户 1 仅 super_admin 持有，普通角色调用直接 403（实测 zhangwei 403）。
- 小修：控制器增加 `super_admin` 校验，非超管即使有权限也强制按默认 fused 检索（`AiKnowledgeSegmentController.java:137`）；实测 admin `mode=vector` 返回 `[]`、默认 fused 返回 `[241]`。
- 定性：诊断能力保留给超管，普通客户端不可改变检索行为；无敏感信息额外泄露（分数原本就返回）。登记为低风险技术债，不删除参数。

## 二、步骤 1/2：AI 起草与提交

### 2.1 落库方式

- 新增草稿表 `ai_sale_order_draft`（SQL：`out/overnight-work/ai-sale-order-draft.sql`），**不生成正式订单**。
- 字段：`tenant_id`、`user_id`、`conversation_id`、`source_text`、`draft_json`、`ai_draft_flag=1`、`status`（0 草稿/1 已提交/2 提交中）、`submitted_order_id`、`submit_diff`、BaseDO。
- 审计：复用 `OperateLogCommonApi` → `system_operate_log`，`type=AI_SALE_ORDER_DRAFT`，`sub_type=CREATE/SUBMIT/DENY`，`biz_id=草稿编号`；租户由当前上下文写入（实测 tenant_id=1）。
- diff：存 `ai_sale_order_draft.submit_diff`（JSON 数组），同时写操作日志 `extra`；查询方式：按草稿 id 查该表或操作日志 `type=AI_SALE_ORDER_DRAFT, biz_id=id`。

### 2.2 链路

- 抽取：`AiSaleOrderDraftService.createDraft`（`:76`）调用默认/会话 ChatModel 生成严格 JSON；优先使用来源 `conversationId` 的模型（`:127`），避免默认模型不可用。
- 主数据：JdbcTemplate 按 tenant_id 精确/模糊匹配 `erp_customer`、`erp_product`，0 条/多条明确报错，不编造。
- 校验：`ErpSaleOrderService.validateSaleOrderForDraft`（`ErpSaleOrderServiceImpl.java:119`）复用手工建单的金额/数量/客户/账户/销售员/表头校验链；提交直接调用 `createSaleOrder`。
- 归属：`getAndCheckOwner` 校验起草人或 super_admin，越权抛 `AI_DRAFT_FORBIDDEN` 并落 DENY 审计。
- 幂等：提交先 `claimSubmit`（0→2），并发只有一个成功；已提交直接返回原 `orderId`（duplicated=true）。

## 三、步骤 3：接口契约

| 接口 | 请求字段 | 响应字段 |
| --- | --- | --- |
| `POST /ai/sale-order/draft/create` | `content: string 必填`（自然语言）；`conversationId: long 可选`（沿用其模型） | `id`、`sourceText`、`aiDraftFlag`、`status`、`submittedOrderId`、`content{customerId,customerName,remark,items[{productId,productName,productUnitId,count,price}]}` |
| `GET /ai/sale-order/draft/get` | `id: long 必填` | 同上 |
| `POST /ai/sale-order/draft/submit` | `id: long 必填`；`customerId/customerName/remark/items` 可选（人工修改值，空则沿用草稿） | `draftId`、`orderId`、`duplicated` |

权限：
- create/get：登录即可（草稿归属校验）；
- submit：`@PreAuthorize("@ss.hasPermission('erp:sale-order:create')")`（`AiSaleOrderDraftController.java:47`），复用手工建单权限。

## 四、步骤 3 实测证据（48085）

| 用例 | 结果 |
| --- | --- |
| 正常起草“给比亚迪汽车工业有限公司下10个涤纶短纤 1.5D×38mm，单价100元，备注AI测试” | `code=0`，draft id=2，客户 6057、产品 7217、数量 10、单价 100、AI 标记=1、状态=0 |
| 人工把数量改为 12 后提交 | `code=0`，orderId=15111；正式单 total_count=12、total_price=**1200**、status=10、remark=AI测试 |
| diff | `submit_diff=[{"field":"items[0].count","aiValue":10,"humanValue":12}]` |
| 同一草稿重复提交 | `code=0`，`{draftId:2, orderId:15111, duplicated:true}`，未产生第二张单 |
| 客户不存在 | `code=1040012000` 客户(不存在客户ABC)在系统中不存在 |
| 数量为负 | `code=1020201013` 销售订单明细(7217)数量必须大于 0（与手工建单同码） |
| 单价为负 | `code=1020201015` 销售订单金额字段(产品单价)不能为负数（与手工建单同码） |
| 他人查草稿（9506 查 9500 的草稿） | `code=1040012007` 无权访问他人的 AI 销售订单草稿，且落 DENY 审计 |
| 无权限用户提交（999999） | `code=403` 没有该操作权限 |
| 审计 | `system_operate_log` 见 id 10535 CREATE / 10536 SUBMIT / 10537-10538 DENY，tenant_id=1，biz_id=2 |

说明：提交时正式单金额首次因草稿默认 `discountPercent=100` 被算成 0，已修正为 0（无优惠）并重新实测为 1200；错误测试单/草稿已清理。

## 五、回归

| 套件 | 本批收尾 | 开工基线 | 增量 |
| --- | --- | --- | --- |
| AI | **169 F0/E0/S85** | 164 | +5；相对任务参考 146 累计 +23（护栏/双路批增量） |
| ERP | **195 F0/E0** | 195 | 0 |
| MES | **230 F0/E0** | 230 | 0 |
| system | **528 F0/E0/S8** | 528 | 0；E 恒 0 |

- L195 租户隔离复测：临时 JUnit 以 tenant 100 调销售订单工具，返回 total=3，与库内 tenant100 实际 3 行一致，未混入 tenant1 的 36 行。
- L194 重排复测：KB 搜索“销售退货流程”返回 `242(0.4588) / 243(0.1546) / 241(0.1419)`，重排后顺序正常。
- 矩阵权限冒烟：zhangwei 问“采购订单列表”→ 明确拒绝（大客户组不在采购上下游范围，仅可查销售订单），留痕正常。
- 正常问答：销售分布 12/24 合计 36，`code=0`。

## 六、改动文件（文件:行）

- 新增 `yudao-module-ai/.../service/sale/AiSaleOrderDraftService.java`（create :76、submit :100、diff :297）
- 新增 `.../controller/admin/sale/AiSaleOrderDraftController.java`（create :32、get :38、submit :45）
- 新增 `.../dal/dataobject/sale/AiSaleOrderDraftDO.java`、`.../dal/mysql/sale/AiSaleOrderDraftMapper.java`
- 新增 `.../controller/admin/sale/vo/AiSaleOrderDraftCreateReqVO.java`、`SubmitReqVO.java`、`RespVO.java`、`Content.java`
- 修改 `yudao-module-erp/.../service/sale/ErpSaleOrderService.java`（validateSaleOrderForDraft 声明）、`ErpSaleOrderServiceImpl.java:119`（校验实现）
- 修改 `yudao-module-ai/pom.xml`（依赖 ERP）
- 修改 `yudao-module-ai/.../enums/ErrorCodeConstants.java`（1_040_012_000~008）
- 新增测试 `AiSaleOrderDraftServiceTest`（4 条）
- SQL：`out/overnight-work/ai-sale-order-draft.sql`

## 七、遗留

1. **默认聊天模型不可用**：租户 1 默认 CHAT 模型 4（TongYi/deepseek-v4-flash）在 DashScope 返回 Model not exist；本批 create 接口优先用 `conversationId` 对应模型（实测 model 6 正常）。无会话调用会走默认模型并失败，需主审决定修默认模型配置或要求前端必传 conversation。
2. 草稿表仅本批新增；未做列表/删除接口（本批只交付起草、查、提交三接口）。
3. 提交权限复用手工建单 `erp:sale-order:create`；未新增权限串。
4. 审计复用 `system_operate_log`；diff 查询按草稿 id 或操作日志 type/bizId。
5. 48083/48084 被既有进程占用，本批使用 48085 并已停止；48082 未重启。
6. 标准 jar：`yudao-server/target/yudao-server.jar`，396,137,928 字节，SHA-256 `44af37085b29b7b46004898949bdf2f63e145715839a01549f180969cf0dd02c`。
7. 本批代码 HEAD `7f222837`；报告提交后以 `git ls-remote myhub refs/heads/main` 回读为准。