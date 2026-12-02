# L196 小修批最终报告：日期数组参数绑定 400

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`
- 基线 HEAD：`f1ecc40a`（L195 后）
- 执行日期：2026-12-02
- 验证实例：临时 48083（已停止）；48082（PID 20580）未操作
- 硬约束：未改账号密码；未碰租户 100；未改业务规则，仅参数绑定；未动前端仓

## 一、复现与根因

### 1.1 复现

临时实例 48083，租户 1 管理员：

| 请求 | 修复前结果 |
| --- | --- |
| `/erp/purchase-order/page?orderTime[0]=2026-12-01&orderTime[1]=2026-12-31` | HTTP 200，业务 code=400：`Failed to convert property value of type 'java.lang.String' to required type 'java.time.LocalDateTime' for property 'orderTime[0]'` |
| 同上，值改为 ISO `2026-12-01T00:00:00.000Z` | 同样 String→LocalDateTime 失败 |
| 同上，值改为毫秒 `1764547200000` | 同样失败 |
| `/erp/sale-shipment/page?createTime[0]=2026-12-01&createTime[1]=2026-12-31` | 同样失败 |
| 同一字段传完整 `2026-12-01 00:00:00` | 200（说明字段上的 `@DateTimeFormat` 对数组元素生效，但只接受单一 pattern） |

### 1.2 根因（一句话）

**问题不在某个 VO 缺注解，而在框架层缺少宽松的全局 String→LocalDateTime 参数转换器**：`LocalDateTime[]` 元素只能按字段 `@DateTimeFormat` 的单一 pattern 解析，前端日期控件/请求库实际会传「纯日期、ISO 带 Z/偏移、毫秒时间戳」等格式，Spring MVC 没有全局兜底，直接绑定失败返回 400。

对照：
- `ErpSaleShipmentPageReqVO.createTime`、`ErpPurchaseOrderPageReqVO.orderTime` 都已有 `@DateTimeFormat(pattern = FORMAT_TIMESTAMP)`，仍会因数组元素格式不匹配失败；
- 原本正常的筛选（如 `/infra/api-access-log/page` 的 `createTime` 日期范围）也走同一 annotation，说明项目既有口径是「VO 注解 + 框架无全局器」，不是单个 VO 的毛病。

### 1.3 修法

新增全局转换器并注册到 MVC：

- `yudao-framework/yudao-spring-boot-starter-web/.../web/core/convert/StringToLocalDateTimeConverter.java`
- 注册点：`YudaoWebAutoConfiguration.java:49`（`WebMvcConfigurer#addFormatters`，54 行 addConverter）

兼容格式：
1. `yyyy-MM-dd HH:mm:ss`（项目既有）
2. `yyyy-MM-dd HH:mm:ss.SSS`
3. `yyyy-MM-dd HH:mm`
4. `yyyy-MM-dd'T'HH:mm:ss` / 带毫秒
5. ISO 带 `Z` 或时区偏移（转换为系统默认时区 LocalDateTime）
6. 纯日期 `yyyy-MM-dd`（按当天 00:00:00）
7. 10 位秒 / 13 位毫秒时间戳

影响面：全局所有 `String → LocalDateTime` 参数绑定（含 `LocalDateTime` 单值、`LocalDateTime[]`、PageReqVO 日期范围）；非法值仍抛 `IllegalArgumentException`，由 Spring MVC 返回 400，不静默吞错。对已有 `@DateTimeFormat` 字段是兜底增强，不改变可解析格式的结果。

## 二、修复后验证

| 场景 | 结果 |
| --- | --- |
| 采购 orderTime：纯日期 / ISO Z / 毫秒 / 完整日期时间 | 全部 200、code=0 |
| 发运 createTime：纯日期 | 200、code=0 |
| 发运 createTime 范围内 `2026-12-01~2026-12-03` | total=**1** |
| 发运 createTime 范围外 `2020 年` | total=**0** |
| 采购 orderTime 范围内 `2026-12-01~2026-12-03` | total=**4** |
| 采购 orderTime 范围外 `2020 年` | total=**0** |
| 对照：`/infra/api-access-log/page` createTime 日期范围 | 200、code=0、total=31（仍正常） |
| 对照：`/system/user/page` createTime 日期范围 | 200、code=0 |

## 三、全量 LocalDateTime[] 扫描

扫描范围：启用模块 system/infra/bpm/erp/mes/oa/ai 的全部 `*PageReqVO.java`。

- 含 `LocalDateTime[]` 字段的 VO：**109 个**，字段：**124 个**。
- 逐字段以 `field[0]=2026-01-01&field[1]=2026-12-31` 请求对应 page 端点（OA 两个端点补 required：`scope=my`、`type=1`）：
  - 绑定成功（HTTP 200、业务 code=0）：**123 个字段**；
  - 唯一未测通：`BpmTaskPageReqVO.createTime`（`/bpm/tasktodo-page` 返回 501，工作流模块在本地配置中禁用，绑定请求未进入 MVC；非绑定失败）。

模块分布：AI 9、BPM 8、ERP 17、Infra 10、MES 34、OA 29、System 17（共 124）。

### 3.1 全清单（VO.字段 → 结果）

```text
ai/AiChatConversationPageReqVO.createTime -> 200/0
ai/AiChatMessagePageReqVO.createTime -> 200/0
ai/AiImagePageReqVO.createTime -> 200/0
ai/AiKnowledgePageReqVO.createTime -> 200/0
ai/AiMindMapPageReqVO.createTime -> 200/0
ai/AiMusicPageReqVO.createTime -> 200/0
ai/AiToolPageReqVO.createTime -> 200/0
ai/AiWorkflowPageReqVO.createTime -> 200/0
ai/AiWritePageReqVO.createTime -> 200/0
infra/ApiAccessLogPageReqVO.beginTime -> 200/0
infra/ApiErrorLogPageReqVO.exceptionTime -> 200/0
bpm/BpmCategoryPageReqVO.createTime -> 200/0
bpm/BpmOALeavePageReqVO.createTime -> 200/0
bpm/BpmProcessExpressionPageReqVO.createTime -> 200/0
bpm/BpmProcessInstanceCopyPageReqVO.createTime -> 200/0
bpm/BpmProcessInstancePageReqVO.createTime -> 200/0
bpm/BpmProcessInstancePageReqVO.endTime -> 200/0
bpm/BpmTaskPageReqVO.createTime -> 200/501
bpm/BpmUserGroupPageReqVO.createTime -> 200/0
infra/CodegenTablePageReqVO.createTime -> 200/0
infra/ConfigPageReqVO.createTime -> 200/0
infra/Demo01ContactPageReqVO.createTime -> 200/0
infra/Demo03StudentErpPageReqVO.createTime -> 200/0
infra/Demo03StudentInnerPageReqVO.createTime -> 200/0
infra/Demo03StudentNormalPageReqVO.createTime -> 200/0
system/DictTypePageReqVO.createTime -> 200/0
erp/ErpFinancePaymentPageReqVO.paymentTime -> 200/0
erp/ErpFinanceReceiptPageReqVO.receiptTime -> 200/0
erp/ErpMrpRunPageReqVO.runTime -> 200/0
erp/ErpProductPageReqVO.createTime -> 200/0
erp/ErpPurchaseInPageReqVO.inTime -> 200/0
erp/ErpPurchaseOrderPageReqVO.orderTime -> 200/0
erp/ErpPurchaseReturnPageReqVO.returnTime -> 200/0
erp/ErpRawOrderPageReqVO.receivedTime -> 200/0
erp/ErpSaleOrderPageReqVO.orderTime -> 200/0
erp/ErpSaleOutPageReqVO.outTime -> 200/0
erp/ErpSaleReturnPageReqVO.returnTime -> 200/0
erp/ErpSaleShipmentPageReqVO.createTime -> 200/0
erp/ErpStockCheckPageReqVO.checkTime -> 200/0
erp/ErpStockInPageReqVO.inTime -> 200/0
erp/ErpStockMovePageReqVO.moveTime -> 200/0
erp/ErpStockOutPageReqVO.outTime -> 200/0
erp/ErpStockRecordPageReqVO.createTime -> 200/0
infra/FileConfigPageReqVO.createTime -> 200/0
infra/FilePageReqVO.createTime -> 200/0
system/LoginLogPageReqVO.createTime -> 200/0
system/MailLogPageReqVO.sendTime -> 200/0
system/MailTemplatePageReqVO.createTime -> 200/0
mes/MesCalPlanPageReqVO.startDate -> 200/0
mes/MesCalPlanPageReqVO.endDate -> 200/0
mes/MesDvCheckPlanPageReqVO.createTime -> 200/0
mes/MesDvCheckRecordPageReqVO.checkTime -> 200/0
mes/MesDvMaintenRecordPageReqVO.maintenTime -> 200/0
mes/MesDvRepairPageReqVO.requireDate -> 200/0
mes/MesMdAutoCodeRulePageReqVO.createTime -> 200/0
mes/MesMdItemPageReqVO.createTime -> 200/0
mes/MesProAndonRecordPageReqVO.createTime -> 200/0
mes/MesProFeedbackPageReqVO.feedbackTime -> 200/0
mes/MesProProcessPageReqVO.createTime -> 200/0
mes/MesProRoutePageReqVO.createTime -> 200/0
mes/MesProTaskIssuePageReqVO.createTime -> 200/0
mes/MesProTaskPageReqVO.createTime -> 200/0
mes/MesProWorkOrderPageReqVO.requestDate -> 200/0
mes/MesProWorkRecordLogPageReqVO.createTime -> 200/0
mes/MesQcIqcPageReqVO.receiveDate -> 200/0
mes/MesQcIqcPageReqVO.inspectDate -> 200/0
mes/MesWmArrivalNoticePageReqVO.arrivalDate -> 200/0
mes/MesWmBarcodeConfigPageReqVO.createTime -> 200/0
mes/MesWmBarcodePageReqVO.createTime -> 200/0
mes/MesWmBatchPageReqVO.produceDate -> 200/0
mes/MesWmBatchPageReqVO.expireDate -> 200/0
mes/MesWmBatchPageReqVO.receiptDate -> 200/0
mes/MesWmItemReceiptPageReqVO.receiptDate -> 200/0
mes/MesWmMiscIssuePageReqVO.issueDate -> 200/0
mes/MesWmMiscReceiptPageReqVO.receiptDate -> 200/0
mes/MesWmOutsourceIssuePageReqVO.issueDate -> 200/0
mes/MesWmOutsourceReceiptPageReqVO.receiptDate -> 200/0
mes/MesWmProductIssuePageReqVO.issueDate -> 200/0
mes/MesWmProductSalesPageReqVO.shipmentDate -> 200/0
mes/MesWmReturnSalesPageReqVO.returnDate -> 200/0
mes/MesWmSnPageReqVO.createTime -> 200/0
mes/MesWmStockTakingTaskPageReqVO.takingDate -> 200/0
system/NotifyMessageMyPageReqVO.createTime -> 200/0
system/NotifyMessagePageReqVO.createTime -> 200/0
system/NotifyTemplatePageReqVO.createTime -> 200/0
oa/OaAnnouncementPageReqVO.createTime -> 200/0
oa/OaAttendancePageReqVO.attendanceTime -> 200/0
oa/OaDiscussionPageReqVO.createTime -> 200/0
oa/OaFileNodePageReqVO.createTime -> 200/0
oa/OaMeetingRoomBookingPageReqVO.startTime -> 200/0
oa/OaMeetingRoomBookingPageReqVO.endTime -> 200/0
oa/OaMeetingRoomBookingPageReqVO.createTime -> 200/0
oa/OaNotePageReqVO.createTime -> 200/0
oa/OaPlanPageReqVO.createTime -> 200/0
oa/OaPlanReportPageReqVO.createTime -> 200/0
oa/OaSchedulePageReqVO.startTime -> 200/0
oa/OaSchedulePageReqVO.overlapTime -> 200/0
oa/OaSealApplyPageReqVO.createTime -> 200/0
oa/OaSealApplyPageReqVO.expectedUseTime -> 200/0
oa/OaSealPageReqVO.purchaseTime -> 200/0
oa/OaSealPageReqVO.enableTime -> 200/0
oa/OaSealPageReqVO.disableTime -> 200/0
oa/OaSupplyApplyPageReqVO.createTime -> 200/0
oa/OaSupplyIssuePageReqVO.createTime -> 200/0
oa/OaTaskPageReqVO.publishTime -> 200/0
oa/OaTravelApplyPageReqVO.createTime -> 200/0
oa/OaTravelReimbursementPageReqVO.createTime -> 200/0
oa/OaVehicleApplyPageReqVO.createTime -> 200/0
oa/OaVehiclePageReqVO.compulsoryInsuranceExpireTime -> 200/0
oa/OaVehiclePageReqVO.commercialInsuranceExpireTime -> 200/0
oa/OaVehiclePageReqVO.inspectionExpireTime -> 200/0
oa/OaVehicleReturnPageReqVO.createTime -> 200/0
oa/OaWorkReportPageReqVO.periodTime -> 200/0
oa/OaWorkReportPageReqVO.createTime -> 200/0
system/OperateLogPageReqVO.createTime -> 200/0
system/RolePageReqVO.createTime -> 200/0
system/SmsChannelPageReqVO.createTime -> 200/0
system/SmsLogPageReqVO.sendTime -> 200/0
system/SmsLogPageReqVO.receiveTime -> 200/0
system/SmsTemplatePageReqVO.createTime -> 200/0
system/SocialUserPageReqVO.createTime -> 200/0
system/TenantPackagePageReqVO.createTime -> 200/0
system/TenantPageReqVO.createTime -> 200/0
system/UserPageReqVO.createTime -> 200/0
```

## 四、回归

| 套件 | 结果 |
| --- | --- |
| ERP | **183 tests，F0/E0**（基线 168 只增不减） |
| AI | **138 tests，F0/E0，Skipped 85**（基线 125，L195 后 138） |
| MES | **230 tests，F0/E0**（基线 230） |
| framework-web 新增单测 | `StringToLocalDateTimeConverterTest` 2 条，F0/E0 |

## 五、交付

- 代码改动：
  - 新增 `StringToLocalDateTimeConverter.java`
  - `YudaoWebAutoConfiguration.java` 注册全局 converter（49/54 行）
  - 新增 converter 单测
- 标准 jar：`E:\xm\yudao-vue-pro\yudao-server\target\yudao-server.jar`，396,056,451 字节，2026-12-02 21:42
- 验证实例 48083 已停止；48082 未操作；未改前端仓
- 提交推送后新 HEAD 以 `git ls-remote myhub refs/heads/main` 为准

## 六、说明

- 修复采用全局转换器，不再给 109 个 VO 逐个加注解，避免“两头堵”和后续新增 VO 重复踩坑。
- `LocalDateTime[]` 的字段注解仍保留；全局转换器只做格式兜底。
- BPM 模块本地禁用，唯一未测通项为模块禁用导致，已在报告注明。