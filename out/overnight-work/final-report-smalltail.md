# 第五部分最终报告：尾部小修七任务 + system 85 error

- 本部分开工 HEAD：`f1c98dc7`（第四部分收尾）
- 本部分收尾 HEAD：见提交记录
- 结论：**七项尾巴全部有结论（5 项已修、1 项审计、1 项系统错误清零），四模块全量回归 F0/E0。**

## 一、L152 退货超限文案：此前已退 / 本次 / 上限

- 文案常量（两处）：
  - `yudao-module-erp/.../enums/ErrorCodeConstants.java:31` 采购：`采购订单项({})退货超限：此前已退({})，本次({})，上限({})，可退剩余({})`
  - `yudao-module-erp/.../enums/ErrorCodeConstants.java:79` 销售：同上口径
- 参数顺序修正（原先把上限放在第一位）：
  - `ErpPurchaseOrderServiceImpl.java:297` → `(productName, oldReturnCount, delta, inCount, remaining)`
  - `ErpSaleOrderServiceImpl.java:433` → `(productName, oldReturnCount, delta, outCount, remaining)`
- 测试：在两份退货并发测试的边界用例中新增文案断言，用正则按顺序取值并按 `BigDecimal.compareTo` 校验三段数字与可退剩余（销售 +1、采购 +1 断言，套件各 5 条全绿）。

## 二、L197 异步租户上下文

- 图片：`AiImageServiceImpl.java:108` 提交任务前捕获 `TenantContextHolder.getTenantId()`；`:114` `executeDrawImage` 收到 `tenantId` 后用 `TenantUtils.execute(tenantId, ...)` 包裹实际绘制与回写。
- 知识库：
  - `AiKnowledgeSegmentService.java:77` / `:128` 异步方法签名新增 `tenantId`，方法体内 `TenantUtils.execute` 恢复上下文；
  - 五个调用点（文档创建/批量/修改/状态、知识库改模型重建）均在调用线程捕获租户传入：`AiKnowledgeDocumentServiceImpl.java:73/102/133/149`、`AiKnowledgeServiceImpl.java:68`。
- 测试：新增 `AiKnowledgeSegmentAsyncTenantTest` 2 条（切片、重建索引），验证异步方法体内租户=调用方、执行后恢复。

## 三、L164 单据金额非负

| 单据 | 校验字段 | 位置 | 新错误码 |
| --- | --- | --- | --- |
| 销售订单 | 优惠率、定金、表头总金额、明细单价/税率 | `ErpSaleOrderServiceImpl.java:292`（创建 :86、修改 :122 调用） | `SALE_ORDER_AMOUNT_NEGATIVE` (1_020_201_015) |
| 采购订单 | 优惠率、定金、明细单价/税率 | `ErpPurchaseOrderServiceImpl.java:162`（创建 :67、修改 :98 调用） | `PURCHASE_ORDER_AMOUNT_NEGATIVE` (1_030_101_013) |
| 发票（蓝/红） | 不含税金额、税额、价税合计 | `ErpFinanceInvoiceServiceImpl.java:249` `validateTotalAmount` | `INVOICE_AMOUNT_NEGATIVE` (1_030_604_014) |

- 发票侧说明：红字票仍由系统按正数请求统一 `negate()` 落库，请求传负数直接拒绝，保留原红冲逻辑。
- 测试：`ErpSaleTotalPriceValidationTest` +3、`ErpPurchaseOrderAmountValidationTest` +3（新增）、`ErpFinanceInvoiceServiceImplTest` +1，均断言错误码且不误伤 0/空值。

## 四、L165 MRP 建议重复生成（核实为真并修复）

- 核实结论：**确有重复路径**。原实现仅在 `demandScope` 字符串完全相同时作废旧待确认建议；先按 `A+B` 运算、再单独按 `A` 重算时 scope 不同，A 的旧建议不会被作废，与新建议并存。
- 修复：`ErpMrpServiceImpl.java:421` 改为读取全部待确认建议，按 `sourceOrderNos` 与本次订单号集合求交集，命中即作废；`:438` 提供交集判断。Mapper 新增 `selectListByStatus` / `updateStatusToVoidedByIds`（条件仅更新 PENDING）。
- 测试：`ErpMrpServiceImplTest` +2（子集重算作废、不相交保留），本类 17 条全绿。

## 五、system 85 error 清零

- 基线：system 526 tests / E85 / F0 / S8，全部集中在 3 个 Spring 测试类，根因均为测试上下文缺少新增依赖 Bean：
  | 测试类 | 错误数 | 根因 | 修法 |
  | --- | --- | --- | --- |
  | `AdminUserServiceImplTest` | 44 | 缺 `ProtectedAccountGuard` | 补 `@MockitoBean` |
  | `PermissionServiceTest` | 24 | 缺 `ProtectedAccountGuard`、`PermissionGrantGuard` | 补两个 `@MockitoBean` |
  | `AdminAuthServiceImplTest` | 17 | 缺 `PermissionService`、`RoleService`、`AccountUnlockService`；登录新增角色校验 | 补 3 个 Mock，并在 `setUp` 默认返回启用管理角色 |
- 全程**未改生产代码**，只补测试装配；system 收尾 **528 tests / E0 / F0 / S8**（+2 为 L200 新测试，E 85→0，F 恒 0，S 不变）。

## 六、L200 薪酬行编辑竞态 + 唯一键

- 代码：`HrPayrollServiceImpl.java:161` `updatePayroll` 改为
  - 不再 `updateById` 整行（避免把旧 `status=DRAFT` 写回）；
  - 只更新可编辑字段，`UpdateWrapper` 带 `id + status=DRAFT` 条件，0 行抛 `PAYROLL_STATUS_CHANGED`；
  - `generateMonth` 捕获唯一键冲突 `DuplicateKeyException`（:152），并发重复生成返回“该月工资表已存在”。
- 唯一键：生产库原为 `uk_month_user(month,user_id)`，缺 `tenant_id`。已核对无重复数据后执行并落盘：
  - SQL：`out/overnight-work/l200-payroll-unique.sql`
  - 现库索引：`uk_tenant_month_user(tenant_id, month, user_id)`，唯一。
- 测试：`HrPayrollServiceTest` +2（草稿条件更新成功、条件更新 0 行报状态已变更），本类 5 条全绿。

## 七、L199 文件模块上行接口只读审计（仅审计，不改代码）

| 接口 | 权限 | 审计结论 |
| --- | --- | --- |
| `POST /infra/file/upload` | 仅登录，无 `@PreAuthorize` | 任意登录用户可上传；未限制类型/大小（取决于 `FileService` 配置） |
| `GET /infra/file/presigned-url` | 仅登录 | 任意登录用户可获取任意 `directory/name` 的上传预签名 |
| `POST /infra/file/create` | 仅登录 | 可登记任意已上传文件记录 |
| `GET /infra/file/{configId}/get/**` | `@PermitAll` + `@TenantIgnore` | 公开下载，路径经 URL 解码后交给 `FileService`；需确保存储层无路径穿越 |
| `GET /get`、`/page` | `infra:file:query` | 正常 |
| `DELETE /delete`、`/delete-list` | `infra:file:delete` | 正常 |

- 按“授权类变更一律不做”约束，未给上行接口补权限字符串；建议主审确认是否新增 `infra:file:upload` 并补角色授权。

## 八、回归（四模块全量）

| 套件 | 本部分收尾 | 基线 | 说明 |
| --- | --- | --- | --- |
| ERP | **195 F0/E0** | 186 | +9（L164 七条、L165 两条；L152 为原有用例内断言） |
| AI | **146 F0/E0/S85** | 142（第一部分收尾） | +4（第二部分 DFA 1 条、L197 2 条及历史增量） |
| MES | **230 F0/E0** | 230 | 未改 |
| system | **528 F0/E0/S8** | 526 / E85 | +2（L200），E 85→0 |

## 九、改动文件

- ERP 主代码：`ErrorCodeConstants.java`、`ErpSaleOrderServiceImpl.java`、`ErpPurchaseOrderServiceImpl.java`、`ErpFinanceInvoiceServiceImpl.java`、`ErpMrpServiceImpl.java`、`ErpMrpSuggestionMapper.java`
- ERP 测试：`ErpSaleReturnConcurrencyTest`、`ErpPurchaseReturnConcurrencyTest`、`ErpSaleTotalPriceValidationTest`、`ErpPurchaseOrderAmountValidationTest`（新增）、`ErpFinanceInvoiceServiceImplTest`、`ErpMrpServiceImplTest`
- AI 主代码：`AiImageServiceImpl.java`、`AiKnowledgeSegmentService.java`、`AiKnowledgeDocumentServiceImpl.java`、`AiKnowledgeServiceImpl.java`
- AI 测试：`AiKnowledgeSegmentAsyncTenantTest`（新增）
- system 主代码：`HrPayrollServiceImpl.java`
- system 测试：`AdminAuthServiceImplTest`、`PermissionServiceTest`、`AdminUserServiceImplTest`、`HrPayrollServiceTest`
- SQL：`out/overnight-work/l200-payroll-unique.sql`

## 十、遗留 / 说明

- L199 仅审计，未做权限加固（授权类变更需主审）。
- 图片异步绘制未单独写单测，按代码路径与知识库同一模式处理；知识库有 2 条单测覆盖。
- 薪酬唯一键只对 `deleted=0/1` 全量生效（与原唯一键一致），软删除后同月同人重建仍会冲突；如需支持重建，应将 `deleted` 纳入唯一键或物理删除，需主审确认。
- 本部分未写租户 100 数据；SQL 仅对本地验证库执行，未触碰 48082 进程。