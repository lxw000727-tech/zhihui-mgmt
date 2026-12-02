# 平台与薪酬小修批最终报告（L172/L171 + HR-S1/S4 + OA-1/OA-2 + 只读核查包）

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`
- 基线 HEAD：`373e505d`（L194 后）
- 执行日期：2026-12-03
- 验证实例：48083（已停止）；48082（PID 40860）未操作
- 硬约束：未改账号密码；未删既有业务数据；未改红线方法体

## 一、L172：ERP「设为默认」写接口权限

### 1.1 修复

| 接口 | 文件:行 | 补充权限串 |
| --- | --- | --- |
| `PUT /erp/warehouse/update-default-status` | `ErpWarehouseController.java:58` | `erp:warehouse:update` |
| `PUT /erp/account/update-default-status` | `ErpAccountController.java:59` | `erp:account:update` |

### 1.2 全 ERP 写接口扫查

对 ERP 全部控制器 POST/PUT/DELETE 扫描：**除上述两处外，无其他写接口缺 `@PreAuthorize`**（create/update/delete/status 均有注解）。

只读接口无注解清单（按要求只列不动，待主审定级）：
- `ErpAccountController.java:88 getWarehouseSimpleList`
- `ErpProductCategoryController.java:80 getProductCategorySimpleList`
- `ErpProductController.java:81 getProductSimpleList`
- `ErpProductUnitController.java:82 getProductUnitSimpleList`
- `ErpSupplierController.java:82 getSupplierSimpleList`
- `ErpCustomerController.java:82 getCustomerSimpleList`
- `ErpStockController.java:74 getStockCount`
- `ErpWarehouseController.java:96 getWarehouseSimpleList`

### 1.3 实机验证（48083）

- zhangwei 调两个 update-default-status：HTTP 200、业务 code **403「没有该操作权限」**（项目统一为 HTTP 200 包业务码）。
- admin：先创建 TEST-PLATFIX 仓库 id=8014、账户 id=9009，再调两个接口均 HTTP 200、code=0。
- 未修改任何既有仓库/账户的默认值。

## 二、L171 + HR-S1：薪酬生成与状态流转

### 2.1 生成只取启用账号

`HrPayrollServiceImpl.java:120`：`getUserListAll()` → `getUserListByStatus(ENABLE)`，停用/离职账号不再生成工资行。

### 2.2 状态流转整月账号校验 + 条件更新

`HrPayrollServiceImpl.java:220/228/242/248`：
- 提交/复核/发放前调用 `validatePayrollUsersEnabled(month)`，遍历该月**全部**工资行，存在非启用/不存在账号 → 整月拒绝，错误码 `PAYROLL_USER_DISABLED(1_030_001_007)`，报文列出账号清单。
- 逐行改为 `UpdateWrapper`：`set status=to WHERE id=? AND status=from`；0 行抛 `PAYROLL_STATUS_CHANGED(1_030_001_006)` 回滚整月；不再 `updateById`。

### 2.3 新增错误码

- `PAYROLL_USER_DISABLED(1_030_001_007)`
- `PAYROLL_STATUS_CHANGED(1_030_001_006)`

### 2.4 单测 + 页面接口

`HrPayrollServiceTest`（3 条）：
1. 生成只调 `getUserListByStatus`，`getUserListAll` 从未调用；
2. 月份内存在停用账号 → `submitMonth` 抛 `PAYROLL_USER_DISABLED`，报文含姓名；
3. 正常流转使用 `update` 条件更新，`updateById` 从未调用。

页面接口（48083）：插入 2099-12 两行 TEST-PLATFIX 工资行（luodan id=9531、不存在用户 999999），luodan 调 `PUT /system/hr-payroll/submit?month=2099-12` → code `1030001007`，报文「工资表存在非启用账号(用户999999(不存在))…」，整月未流转。

## 三、HR-S4：删岗位用户引用校验

`PostServiceImpl.java:67/73/79/84`：
- 单个删除：先校验存在，再查 `user_post`；有引用抛 `POST_HAS_USER(1_002_005_004)`（报文含岗位名），不再删除。
- 批量删除：空列表直接返回；逐个校验存在性（不存在抛 `POST_NOT_FOUND`）；统一校验用户引用后删除。

单测：`PostServiceImplTest` 新增 2 条（有引用拒删、批删含不存在 id 拒删），全绿。

## 四、OA-1/OA-2：OA 控制器权限注解

### 4.1 分类控制器

| 控制器 | 端点 | 权限串 |
| --- | --- | --- |
| OaContactCategoryController | create / update / delete | `oa:contact:create/update/delete` |
| OaNoteCategoryController | create / update / delete | `oa:note:create/update/delete` |

查询端点原 `oa:contact:query` / `oa:note:query` 未动。

### 4.2 邮件消息控制器（12 个端点）

沿用 `oa:mail-account:*` 体系（该控制器类级原有 query）：

| 端点 | 权限串 |
| --- | --- |
| compose / page / get / attachment | `oa:mail-account:query` |
| sync / update-read / restore | `oa:mail-account:update` |
| delete | `oa:mail-account:delete` |
| save-draft（json）/ send（json）/ save-draft（multipart）/ send（multipart） | `oa:mail-account:create` |

服务层归属校验未改。

## 五、只读核查包

### 5.1 @TenantIgnore 全量清单

见附录 A（file:line + 所在方法/类）。

### 5.2 Mapper `${}` 清单

Mapper XML + 注解 SQL 共 **137** 处：
- **113 处**为 `${@类@常量...}` 静态表达式（枚举/租户上下文取值），非用户输入拼接；
- **24 处**为运行期拼接，主要集中在 IoT TDengine 动态 SQL：
  - 参数值拼接：`${deviceId}`、`${reqVO.deviceId}`、`${productId}`、`${device.id}`、`${device.productId}`
  - 列名/字段名拼接：`${field.field}`、`${field.type}`、`${field.length}`、`${reqVO.identifier}`（经 `TDengineTableField@buildFieldName` 包装）
  - 完整逐条见附录 B；静态表达式按文件聚合列出。

### 5.3 role_menu（13535–13551）

| 菜单 | 类型 | 权限串 | 授予角色 |
| --- | --- | --- | --- |
| 13535 MRP运算 | 页面 | — | gm, gm_assistant, plan_manager, plan_staff, prod_manager, super_admin, viewer_audit |
| 13536 MRP建议 | 页面 | — | 同上 |
| 13537 MRP运算查询 | 按钮 | erp:mrp:query | 同上 |
| 13538 MRP运算执行 | 按钮 | erp:mrp:generate | plan_manager, plan_staff, super_admin |
| 13539 MRP建议查询 | 按钮 | erp:mrp:query | gm, gm_assistant, plan_manager, plan_staff, prod_manager, super_admin, viewer_audit |
| 13540 MRP建议改量 | 按钮 | erp:mrp:update | plan_manager, plan_staff, super_admin |
| 13541 MRP建议转单 | 按钮 | erp:mrp:convert | plan_manager, plan_staff, super_admin |
| 13542 发票管理 | 页面 | erp:finance-invoice:query | fin_accountant, fin_manager, gm, gm_assistant, super_admin, viewer_audit |
| 13543 登记发票 | 按钮 | erp:finance-invoice:create | fin_accountant, super_admin |
| 13544 作废发票 | 按钮 | erp:finance-invoice:update | fin_accountant, fin_manager, super_admin |
| 13545 原始订单 | 页面 | erp:raw-order:query | gm, gm_assistant, sale_clerk, sale_manager, sale_staff, super_admin, viewer_audit |
| 13546 原始订单录入 | 按钮 | erp:raw-order:create | sale_clerk, sale_manager, sale_staff, super_admin |
| 13547 原始订单修正 | 按钮 | erp:raw-order:update | sale_clerk, sale_manager, sale_staff, super_admin |
| 13548 原始订单转换 | 按钮 | erp:raw-order:convert | sale_manager, sale_staff, super_admin |
| 13549 原始订单关闭 | 按钮 | erp:raw-order:close | sale_manager, super_admin |
| 13550 原始订单重开 | 按钮 | erp:raw-order:open | sale_manager, super_admin |
| 13551 原始订单作废 | 按钮 | erp:raw-order:void | sale_manager, super_admin |

### 5.4 同时持有 review + pay 的角色

仅 **super_admin**（租户 1）。

### 5.5 OA 物理表 tenant_id

`oa_*` 表共 48 张，**全部存在 `tenant_id` 列**，无缺列。

### 5.6 yudao.ai.web-search.enable

- 当前值：**true**
- 来源：`yudao-server/src/main/resources/application.yaml:272`（yaml，非库配置）；`application-local.yaml` 无覆盖。
- api-key 为环境变量占位 `${WEB_SEARCH_API_KEY:sk-xxxx}`。

## 六、回归与交付

| 套件 | 结果 |
| --- | --- |
| system | **526 tests，F0，E85，S8**（基线 521 + 新增 5；E85 与基线恒等，DIFF=0） |
| ERP | **183 tests，F0/E0** |
| MES | **230 tests，F0/E0** |
| AI | **141 tests，F0/E0**（L194 基线 141，无回退） |

- 标准 jar：`E:\xm\yudao-vue-pro\yudao-server\target\yudao-server.jar`，396,059,766 字节，2026-12-03 00:47
- 48083 已停止；48082 未操作；无既有数据删除
- TEST-PLATFIX 测试数据（保留）：仓库 8014、账户 9009、工资月 2099-12（行 694/695）
- 提交推送后新 HEAD 以 `git ls-remote myhub refs/heads/main` 为准

## 七、附录 A：@TenantIgnore 清单

- `yudao-module-ai\src\main\java\cn\iocoder\yudao\module\ai\controller\admin\image\AiImageController.java:99 -> method midjourneyNotify`
- `yudao-module-fms\src\main\java\cn\iocoder\yudao\module\fms\dal\dataobject\config\FmsSubjectTemplateDO.java:23 -> class FmsSubjectTemplateDO`
- `yudao-module-fms\src\main\java\cn\iocoder\yudao\module\fms\dal\dataobject\report\FmsReportTemplateDO.java:22 -> class FmsReportTemplateDO`
- `yudao-module-hrm\src\main\java\cn\iocoder\yudao\module\hrm\dal\dataobject\salary\config\HrmSalaryOptionTemplateDO.java:23 -> class HrmSalaryOptionTemplateDO`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\controller\admin\file\FileController.java:103 -> method getFileContent`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\dal\dataobject\codegen\CodegenColumnDO.java:21 -> class CodegenColumnDO`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\dal\dataobject\codegen\CodegenTableDO.java:23 -> class CodegenTableDO`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\dal\dataobject\config\ConfigDO.java:23 -> class ConfigDO`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\dal\dataobject\db\DataSourceConfigDO.java:19 -> class DataSourceConfigDO`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\dal\dataobject\file\FileConfigDO.java:36 -> class FileConfigDO`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\dal\dataobject\file\FileContentDO.java:26 -> class FileContentDO`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\dal\dataobject\file\FileDO.java:23 -> class FileDO`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\dal\dataobject\job\JobDO.java:24 -> class JobDO`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\dal\dataobject\job\JobLogDO.java:26 -> class JobLogDO`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\job\job\JobLogCleanJob.java:33 -> method execute`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\job\logger\AccessLogCleanJob.java:34 -> method execute`
- `yudao-module-infra\src\main\java\cn\iocoder\yudao\module\infra\job\logger\ErrorLogCleanJob.java:34 -> method execute`
- `yudao-module-im\src\main\java\cn\iocoder\yudao\module\im\controller\admin\rtc\ImRtcLiveKitController.java:51 -> method webhook`
- `yudao-module-iot\yudao-module-iot-biz\src\main\java\cn\iocoder\yudao\module\iot\api\device\IoTDeviceApiImpl.java:85 -> method getModbusDeviceConfigList`
- `yudao-module-iot\yudao-module-iot-biz\src\main\java\cn\iocoder\yudao\module\iot\service\device\IotDeviceServiceImpl.java:282 -> method getDeviceFromCache`
- `yudao-module-iot\yudao-module-iot-biz\src\main\java\cn\iocoder\yudao\module\iot\service\device\IotDeviceServiceImpl.java:289 -> method getDeviceFromCache`
- `yudao-module-iot\yudao-module-iot-biz\src\main\java\cn\iocoder\yudao\module\iot\service\product\IotProductServiceImpl.java:130 -> method getProductFromCache`
- `yudao-module-iot\yudao-module-iot-biz\src\main\java\cn\iocoder\yudao\module\iot\service\rule\scene\IotSceneRuleServiceImpl.java:165 -> method getSceneRuleListByProductIdAndDeviceIdFromCache`
- `yudao-module-iot\yudao-module-iot-biz\src\main\java\cn\iocoder\yudao\module\iot\service\thingmodel\IotThingModelServiceImpl.java:158 -> method getThingModelListByProductIdFromCache`
- `yudao-module-iot\yudao-module-iot-biz\src\main\java\cn\iocoder\yudao\module\iot\service\thingmodel\IotThingModelServiceImpl.java:469 -> method deleteThingModelListCache0`
- `yudao-module-mp\src\main\java\cn\iocoder\yudao\module\mp\controller\admin\open\MpOpenController.java:46 -> method handleMessage`
- `yudao-module-mp\src\main\java\cn\iocoder\yudao\module\mp\controller\admin\open\MpOpenController.java:71 -> method checkSignature`
- `yudao-module-pms\src\main\java\cn\iocoder\yudao\module\pms\controller\admin\kb\interaction\PmsKnowledgeDocumentShareController.java:88 -> method getDocumentByToken`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\controller\admin\captcha\CaptchaController.java:30 -> method get`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\controller\admin\captcha\CaptchaController.java:40 -> method check`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\controller\admin\sms\SmsCallbackController.java:28 -> method receiveAliyunSmsStatus`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\controller\admin\sms\SmsCallbackController.java:38 -> method receiveTencentSmsStatus`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\controller\admin\sms\SmsCallbackController.java:49 -> method receiveHuaweiSmsStatus`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\controller\admin\sms\SmsCallbackController.java:58 -> method receiveQiniuSmsStatus`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\controller\admin\tenant\TenantController.java:46 -> method getTenantIdByName`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\controller\admin\tenant\TenantController.java:56 -> method getTenantSimpleList`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\controller\admin\tenant\TenantController.java:66 -> method getTenantByWebsite`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\controller\app\tenant\AppTenantController.java:35 -> method getTenantByWebsite`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\dict\DictDataDO.java:19 -> class DictDataDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\dict\DictTypeDO.java:26 -> class DictTypeDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\mail\MailAccountDO.java:23 -> class MailAccountDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\mail\MailLogDO.java:34 -> class MailLogDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\mail\MailTemplateDO.java:25 -> class MailTemplateDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\notify\NotifyTemplateDO.java:28 -> class NotifyTemplateDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\oauth2\OAuth2ClientDO.java:26 -> class OAuth2ClientDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\permission\MenuDO.java:22 -> class MenuDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\sms\SmsChannelDO.java:24 -> class SmsChannelDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\sms\SmsCodeDO.java:25 -> class SmsCodeDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\sms\SmsLogDO.java:31 -> class SmsLogDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\sms\SmsTemplateDO.java:28 -> class SmsTemplateDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\tenant\TenantDO.java:29 -> class TenantDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\dataobject\tenant\TenantPackageDO.java:27 -> class TenantPackageDO`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\mysql\oauth2\OAuth2AccessTokenMapper.java:19 -> ?`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\dal\mysql\oauth2\OAuth2RefreshTokenMapper.java:21 -> ?`
- `yudao-module-system\src\main\java\cn\iocoder\yudao\module\system\job\token\TokenCleanJob.java:33 -> method execute`
- `yudao-module-pay\src\main\java\cn\iocoder\yudao\module\pay\controller\admin\notify\PayNotifyController.java:66 -> method notifyOrder`
- `yudao-module-pay\src\main\java\cn\iocoder\yudao\module\pay\controller\admin\notify\PayNotifyController.java:88 -> method notifyRefund`
- `yudao-module-pay\src\main\java\cn\iocoder\yudao\module\pay\controller\admin\notify\PayNotifyController.java:110 -> method notifyTransfer`

## 八、附录 B：Mapper ${} 清单

非静态表达式逐条：
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDeviceMessageMapper.xml:33` `${deviceId}` → 参数值拼接
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDeviceMessageMapper.xml:51` `${reqVO.deviceId}` → 参数值拼接
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDeviceMessageMapper.xml:73` `${deviceId}` → 参数值拼接
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:8` `${productId}` → 参数值拼接
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:12` `${productId}` → 参数值拼接
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:16` `${field.field}` → 列名/类型/长度拼接（schema 驱动）
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:16` `${field.type}` → 列名/类型/长度拼接（schema 驱动）
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:18` `${field.length}` → 列名/类型/长度拼接（schema 驱动）
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:28` `${productId}` → 参数值拼接
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:29` `${field.field}` → 列名/类型/长度拼接（schema 驱动）
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:29` `${field.type}` → 列名/类型/长度拼接（schema 驱动）
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:31` `${field.length}` → 列名/类型/长度拼接（schema 驱动）
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:36` `${productId}` → 参数值拼接
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:37` `${field.field}` → 列名/类型/长度拼接（schema 驱动）
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:37` `${field.type}` → 列名/类型/长度拼接（schema 驱动）
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:39` `${field.length}` → 列名/类型/长度拼接（schema 驱动）
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:44` `${productId}` → 参数值拼接
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:45` `${field.field}` → 列名/类型/长度拼接（schema 驱动）
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:49` `${device.id}` → 参数值拼接
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:50` `${device.productId}` → 参数值拼接
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:51` `${device.id}` → 参数值拼接
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:66` `${productId}` → 参数值拼接
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml:72` `${reqVO.deviceId}` → 参数值拼接

静态表达式按文件汇总（共 114 处，均为 `${@类@常量}`）：
- `yudao-module-crm\src\main\resources\mapper\permission\CrmOwnerRecordMapper.xml`：4 处
- `yudao-module-crm\src\main\resources\mapper\statistics\CrmStatisticsCustomerMapper.xml`：14 处
- `yudao-module-crm\src\main\resources\mapper\statistics\CrmStatisticsPerformanceMapper.xml`：5 处
- `yudao-module-crm\src\main\resources\mapper\statistics\CrmStatisticsPerformanceTargetMapper.xml`：2 处
- `yudao-module-crm\src\main\resources\mapper\statistics\CrmStatisticsProductMapper.xml`：1 处
- `yudao-module-crm\src\main\resources\mapper\statistics\CrmStatisticsRankMapper.xml`：4 处
- `yudao-module-erp\src\main\resources\mapper\statistics\ErpPurchaseStatisticsMapper.xml`：2 处
- `yudao-module-erp\src\main\resources\mapper\statistics\ErpSaleStatisticsMapper.xml`：2 处
- `yudao-module-iot\yudao-module-iot-biz\src\main\resources\mapper\device\IotDevicePropertyMapper.xml`：5 处
- `yudao-module-mall\yudao-module-statistics\src\main\resources\mapper\infra\ApiAccessLogStatisticsMapper.xml`：2 处
- `yudao-module-mall\yudao-module-statistics\src\main\resources\mapper\member\MemberStatisticsMapper.xml`：5 处
- `yudao-module-mall\yudao-module-statistics\src\main\resources\mapper\pay\PayWalletStatisticsMapper.xml`：5 处
- `yudao-module-mall\yudao-module-statistics\src\main\resources\mapper\product\ProductStatisticsMapper.xml`：12 处
- `yudao-module-mall\yudao-module-statistics\src\main\resources\mapper\trade\AfterSaleStatisticsMapper.xml`：2 处
- `yudao-module-mall\yudao-module-statistics\src\main\resources\mapper\trade\BrokerageStatisticsMapper.xml`：2 处
- `yudao-module-mall\yudao-module-statistics\src\main\resources\mapper\trade\TradeOrderStatisticsMapper.xml`：13 处
- `yudao-module-mes\src\main\resources\mapper\home\MesHomeStatisticsMapper.xml`：6 处
- `yudao-module-mes\src\main\resources\mapper\qc\pendinginspect\MesQcPendingInspectMapper.xml`：20 处
- `yudao-module-wms\src\main\resources\mapper\home\WmsHomeStatisticsMapper.xml`：8 处