# 上线硬化批（后端）· 执行日志

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`，开工 HEAD `fed04f2b`（验收代走批收尾）
- 正式实例 **48082 不动、不重启**；实测使用临时实例 **48085**（新 jar）；用户 Redis 6379 不动，配额/单号故障实测使用本批自建 **6380**
- 租户 100 冻结只读；账号密码全部不动（用户 2026-12-04 拍板）
- 备注：本批所有测试单据备注“上线硬化20261204”

## 步骤 0 · 全仓复扫清单（2026-12-04 12:40–12:46）

### ① @PermitAll 接口清单（逐项定性，共 21 个文件 / 58 处）

| 文件 | 接口 | 定性 |
| --- | --- | --- |
| `infra/.../file/FileController.java:105` | `GET /infra/file/{configId}/get/**` 下载文件 | **待修（L199）** |
| `ai/.../image/AiImageController.java:98` | `POST /ai/image/midjourney/notify` Midjourney 回调 | 保留：外部回调，无用户上下文，靠 Midjourney 侧约定 |
| `im/.../rtc/ImRtcLiveKitController.java:50` | `POST /im/rtc/webhook` LiveKit 回调 | 保留：外部 webhook |
| `member/.../app/auth/AppAuthController` 10 处 | 登录/登出/刷新/短信/社交/小程序登录 | 保留：登录前入口 |
| `member/.../app/level`、`signin/config`、`social`、`user/reset-password` 6 处 | 会员端公开查询/绑定/重置 | 保留：会员 App 既有公开能力（非本租户后台） |
| `pay/.../notify/PayNotifyController` 3 处 | 支付/退款/转账渠道回调 | 保留：渠道回调 |
| `pay/.../demo` 3 处、`wallet-recharge` 2 处 | 支付示例回调/钱包充值回调 | 保留：内部回调，服务内校验 |
| `pms/.../PmsKnowledgeDocumentShareController:87` | 分享令牌取文档 | 保留：令牌即凭证（本批不改） |
| `system/.../auth/AuthController` 9 处 | 登录/注册/短信/重置/社交 | 保留：登录前入口 |
| `system/.../captcha/CaptchaController` 2 处 | 验证码获取/校验 | 保留：登录前入口 |
| `system/.../oauth2/OAuth2OpenController` 3 处 | OAuth2 token 端点 | 保留：OAuth2 协议入口 |
| `system/.../sms/SmsCallbackController` 4 处 | 短信状态回调 | 保留：渠道回调 |
| `system/.../tenant/TenantController` 3 处 + `app/tenant` 1 处 | 租户名/域名查租户、租户简表 | 保留：登录页需要 |
| `system/.../app/dict`、`app/area` 2 处 | 字典/地区公开查询 | 保留：前端公共数据 |

结论：本批只收紧 `FileController` 下载口；其余均为登录前入口或外部回调，不属“知道路径就能下”的弱凭证问题。

### ② fail-open 点

| 位置 | 现状 | 定性 |
| --- | --- | --- |
| `AiChatQuotaService.java:49-51` | Redis 异常 catch 后 `log.warn` 并放行 | **待修（本批步骤2）** |
| `PermissionGrantGuard.java:99/147/169` | 无登录上下文（系统内部调用）直接放行 | 保留：系统调用路径，已有注释与审计 |
| `ProtectedAccountGuard.java:92-112` | 无登录上下文系统调用放行并 warn | 保留：同上 |
| `CrmPermissionAspect.java:49` | 无登录用户（定时任务/异步）不走数据权限 | 保留：框架既定系统调用语义 |
| `AccountUnlockService.resolveTenantId()` | 租户上下文为空回退 `1L` | **待修（本批步骤5）**：隐式默认租户 |
| `TenantSecurityWebFilter` | 无租户头且未登录 → 400 拒绝 | 已 fail-closed，无需改 |
| `TenantRedisCacheManager` | 无租户时 key 不加租户后缀 | 保留：无租户上下文即全局缓存语义 |

### ③ 配置/代码默认值与示例值

| 位置 | 值类型 | 定性 |
| --- | --- | --- |
| `application.yaml:307-308` | API 加密 AES 请求/响应密钥（上游公开默认） | **在用配置（enable=false 未生效）；本批轮换为环境变量** |
| `application.yaml:309-310`（注释） | 示例 RSA 私钥/公钥 | **示例值；本批删除** |
| `ApiEncryptTest.java:60` | 同一 AES 默认字面量 | **示例/测试值；本批替换，确保全仓命中 0** |
| `ApiEncryptTest.java:74`、`admin123` | 示例 RSA 公钥、示例口令 | 示例值：测试类内，仅打印加密结果；登记不改（用户拍板口令不动） |
| `application.yaml:81` | MyBatis-Plus 字段加密口令（上游默认） | 配置项：当前无业务字段使用框架 `EncryptTypeHandler`（AI 密钥用独立 `AI_API_KEY_ENCRYPT_KEY`）；**登记为新增观察项，不改**（改动会牵连潜在存量密文） |
| `application-local.yaml:60/73`、`application-dev.yaml:52/57` | DB 口令 `123456` | 本地/开发环境连接串；**登记不改**（改则本机不可用） |
| `application-local.yaml:22` druid 控制台账号密码为空 | 本地 Druid 无登录 | 仅 local/dev；prod 无该配置（步骤6 收紧并实测） |

### ④ Swagger/Knife4j、Druid、Actuator 暴露状态

| 端点 | local | dev | prod（当前，无 application-prod.yaml） |
| --- | --- | --- | --- |
| springdoc `/v3/api-docs`、`/swagger-ui` | `enabled: true`（base application.yaml） | 同 local | **同 base：enabled=true**（待收紧） |
| knife4j | `enable: true`（base） | 同 local | **enable=true**（待收紧） |
| Druid stat-view-servlet `/druid/*` | `enabled: true`，`login-username/password` 空 | 同 local | 无配置；druid starter 默认不注册（待 prod 实测确认） |
| Actuator `/actuator/*` | `exposure.include: '*'` | 同 local | 无配置；Spring Boot 默认仅 health/info（待 prod 实测确认） |
| 安全兜底 | 以上均不在 `permit-all_urls`，走 `anyRequest().authenticated()` | 同 | 同 |

### ⑤ 文件下载公共场景

- 系统 logo、默认头像、消息图标均为前端打包静态资源（`tuopu-ui/src/assets/imgs/*`），**不走** L199。
- 前端全仓无 `/{configId}/get/` 直写调用；但上传接口返回的 `url` 就是该下载地址（`AbstractFileClient.formatFileUrl`），会被 `<img :src>`、附件链接直接引用，浏览器不带 `Authorization` 头。
- 当前 master 文件配置为 DB 存储（id=4），`infra_file` 10 条记录均为 `/admin-api/infra/file/4/get/...` 形式；`system_users.avatar` 中指向该口的记录为 **0** 条。
- **结论：选路线 B（签名 URL）**。纯登录鉴权会让 `<img>` 直引全部失效；签名 URL 可在上传时生成、无需登录头，同时满足“裸 URL 拒绝/过期拒绝/篡改拒绝/跨租户拒绝”。

### ⑥ 单号生成器盘点

- 唯一实现：`ErpNoRedisDAO.generate(prefix)`，key `erp:seq_no:{PREFIX}{yyyyMMdd}`，Redis `INCR` + 1 天过期，格式 `PREFIX+yyyyMMdd+6位`。
- 共 12 个前缀 / 16 处调用：

| 前缀 | 表 | 调用点 |
| --- | --- | --- |
| XSDD | erp_sale_order | ErpSaleOrderServiceImpl:100 |
| XSCK | erp_sale_out | ErpSaleOutServiceImpl:94 |
| XSTH | erp_sale_return | ErpSaleReturnServiceImpl:91 |
| TKD | erp_sale_refund | ErpSaleRefundServiceImpl:139,177 |
| FY | erp_sale_shipment | ErpSaleShipmentServiceImpl:205 |
| CGDD | erp_purchase_order | ErpPurchaseOrderServiceImpl:77 |
| CGRK | erp_purchase_in | ErpPurchaseInServiceImpl:84 |
| CGTH | erp_purchase_return | ErpPurchaseReturnServiceImpl:79 |
| FKD | erp_finance_payment | ErpFinancePaymentServiceImpl:90 |
| SKD | erp_finance_receipt | ErpFinanceReceiptServiceImpl:90 |
| QTRK/QCKD/QCDB/QCPD | erp_stock_in/out/move/check | 各 Service 对应行 |
| MRP | erp_mrp_run | ErpMrpServiceImpl:165 |

- 重启后计数来源：仅 Redis，无 DB 对齐；Redis 丢键即从 1 开始，与库内当日最大号冲突（代走批实测 XSDD 2 vs 4、SKD 1 vs 3）。
- **修复方案**：`generate` 内先查库内当日最大号（前缀→表固定映射，显式 tenant_id、deleted=0），用 Redis Lua 原子“低于 max 先抬到 max 再 INCR”，格式/前缀不变；DB 只读、无新增表。

### ⑦ 权限归属与发运状态机（只读核对）

授权表（`system_menu` × `system_role_menu`，租户 1）：

| 动作 | 权限串 | 授权角色 |
| --- | --- | --- |
| 销售订单审核 | `erp:sale-order:update-status` | **sale_manager、gm、super_admin** |
| 销售出库审核 | `erp:sale-out:update-status` | **wh_manager、gm、super_admin** |
| 收款单审核 | `erp:finance-receipt:update-status` | **fin_manager、gm、super_admin** |
| 发运单创建/装车/发运/签收/补录 | `erp:sale-shipment:create/load/ship/sign/update` | **ship_staff、super_admin** |
| 发运单取消 | `erp:sale-shipment:cancel` | super_admin |

结论：
1. **职责分离成立**：业务员/仓管员/会计只有建单权，审核权在经理/总经理角色；发运由 ship_staff 专岗。代走批 wangfang(wh_staff)/zhangwei(sale_staff)/linjing(fin_accountant) 无审核权属预期设计，不是缺陷。
2. 发运状态机：`ship` 要求 status=1 已装车；`sign` 要求 status=2 在途（`ErpSaleShipmentServiceImpl:341`），**“到达”(node 3) 是可选里程碑**，签收不要求先登记到达；与代走批时间线 0→1→2→4 一致。
3. 待核项关闭：经理本人审核路径存在（sale_manager/wh_manager/fin_manager/gm），发运权归 ship_staff，到达节点非必经。
---

## 步骤 1 · L199 下载鉴权（路线 B：签名 URL）

选路线 B 的理由：上传接口返回的 `url` 就是 `/admin-api/infra/file/{configId}/get/**`（`AbstractFileClient.formatFileUrl`），会被 `<img>`/附件链接直引，浏览器不带 `Authorization`；纯登录鉴权会打断现有展示。签名 URL 可在上传时生成，满足“裸 URL 拒绝 / 过期拒绝 / 篡改拒绝 / 跨租户拒绝”。

实现：
- 新增 `FileDownloadSignService`：HMAC-SHA256，签名串 `v1|configId|path|tenantId|expireEpochSecond`，密钥仅环境变量 `YUDO_FILE_DOWNLOAD_SIGN_SECRET`，缺失即 fail-closed；有效期默认 365 天（`yudao.file.download.sign-expire-seconds`）。
- `FileController`：签名优先；无签名要求登录并按登录租户校验；归属用 `infra_file.creator` 反查 `system_users.tenant_id`（表无 tenant_id 列）；新增 `GET /infra/file/sign-url`（`infra:file:query` + 归属校验）用于换新。
- `FileServiceImpl.createFile`：服务端上传返回的内部 URL 自动追加签名（库内 url 同值）；`createFile(FileCreateReqVO)` 直传回填同理。

48085 实测（文件 `attachment/20261203/l199-upload.txt`，configId=4，creator=9500/tenant1）：

| 用例 | 结果 |
| --- | --- |
| 未登录裸 URL | HTTP 403 `{"code":403,"msg":"文件下载需要登录或有效签名"}` |
| 登录（admin token）裸 URL | HTTP 200，10 bytes |
| `GET /infra/file/sign-url` | code=0，返回 `...?expire=...&tenant=1&sign=...` |
| 有效签名下载 | HTTP 200，10 bytes |
| 篡改签名末位 | HTTP 403 `文件访问签名无效或已过期` |
| 过期签名（手工构造 expire=now-3600） | HTTP 403 同上 |
| 跨租户有效签名（tenant=100 签 tenant1 文件） | HTTP 403 `无权访问其他租户的文件` |
| 登录 tenant1 + tenant100 签名 | HTTP 403 `文件访问签名与当前租户不匹配` |
| 上传返回 URL | 已带 `expire/tenant/sign`；库内 `infra_file.url` 同值；下载 HTTP 200，25 bytes（新文件 id=2340） |

租户 100 既有文件：`infra_file` 全表 creator 均为 tenant1 或系统账号（creator=1），**无 tenant100 素材**，跨租户用例以“tenant100 有效签名 + tenant1 文件”覆盖，未向租户 100 写任何数据。

## 步骤 2 · AI 配额 fail-closed

实现：`AiChatQuotaService` 的 Redis 异常分支由 `warn + 放行` 改为 `ERROR + AUDIT 标记 + 抛 CHAT_QUOTA_UNAVAILABLE(1040004003)`；正常上限/拦截码 `1040004002` 不变。

48085（独立 Redis 6380）实测：

| 场景 | 结果 |
| --- | --- |
| 正常（key=0 → 调用一次） | code=0，key 计数=1 |
| 超限（key=200，日上限 200） | code=1040004002「今日 AI 调用次数已达上限（200 次）」 |
| 配额写失败注入（`CONFIG SET maxmemory 1`，读可用、INCR 失败） | **code=1040004003**「AI 配额校验暂不可用（Redis 异常），本次调用已拒绝」；日志 `AiChatQuotaService:53 ERROR [checkAndIncrement][AUDIT][配额存储不可用，fail-closed 拒绝] tenant(1) user(9500)` |
| 恢复（maxmemory=0、删 key） | code=0，恢复正常 |
| 直接停 6380 | 请求在认证层即失败（HTTP 200/body code=500 系统异常，日志 `OAuth2AccessTokenRedisDAO` 连接拒绝）；未到达配额分支 |

说明：停掉整个 Redis 时登录令牌校验先失败（与“Redis 宕机系统整体不可用”的判断一致），故 fail-closed 分支用“仅写失败”注入取到精确证据；用户 Redis 6379 全程未停、未写。验证后 6380 已恢复常规参数。

## 步骤 3 · AES 后端轮换与交接

- 生成新的 32 位数字请求/响应密钥与 64 字符下载签名密钥；仅写入两仓外 `E:\xm\hardening-handoff.local`（未跟踪），并设置为 Windows 用户环境变量：`YUDO_API_ENCRYPT_REQUEST_KEY`、`YUDO_API_ENCRYPT_RESPONSE_KEY`、`YUDO_FILE_DOWNLOAD_SIGN_SECRET`。
- `application.yaml` 改为 `${...:}` 占位；`api-encrypt.enable` 保持 false（未改变开关状态）。
- 48085 以 `--yudao.api-encrypt.enable=true` 启动后实测：
  - 构造 AES 加密登录 JSON，带 `X-Api-Encrypt` 头 → `code=0`，拿到 token（请求解密成功）；
  - `GET /infra/file/encrypt-probe`（`@ApiEncrypt(response=true)`，仅 `infra:file:query`/超管可调）→ 返回 108 字符 Base64 密文；用响应密钥解密得到 `{"code":0,"msg":"","data":{"probe":"hardening-20261204","ok":true}}`（响应加密/解密成功）。
- 旧默认值清零：全仓 `git grep` 旧请求键、旧响应键、示例 RSA 私钥均 **0 命中**；`hardening-handoff.local` 未被跟踪。

切换顺序（已写入 `out/overnight-work/aes-rotation-handoff.md`）：① 后端环境变量已设（本批完成）→ ② 前端硬化批改前端值 → ③ 用户同时重启 48082（换新 jar）与前端 dev。**切换前不要单独重启前端或单独换 jar**，否则新旧密钥不配套会断加解密。

## 步骤 4 · L213 单号生成器对齐

实现：`ErpNoRedisDAO.generate` 先按“前缀→表”固定映射查库内当日最大号（显式 tenant_id、deleted=0），再用 Lua 原子执行“计数 < max 时先 SET 到 max，再 INCR”；单号格式、前缀、1 天过期不变；查询失败退回纯 Redis 计数并由调用方唯一性校验兜底。

48085 + 6380 三项探针：

| 探针 | 结果 |
| --- | --- |
| ① 正常建单（库内当日 max=000005，Redis 空） | 订单 15117 → **XSDD20261204000006**，无撞号 |
| ② 人为把 XSDD 计数压到 1 | 订单 15118 → **XSDD20261204000007**（接在库内 max 之后） |
| ③ 停掉并重启 6380（计数清空） | 订单 15119 → **XSDD20261204000008** |
| 其他单据抽检 | 出库 15611 → **XSCK20261204000002**；收款 17047 → **SKD20261204000005** |

**销售链有条件关项探针：三项全过，单号生成不再依赖 Redis 计数与库内一致，关项条件满足。**

## 步骤 5 · L214 + AccountUnlock

- `DeptDataPermissionRule`：self=true 但表无 user 列时，若注册了部门列则回退为“当前登录用户本部门”过滤；无部门列/无 deptId 时返回 null（跳过本表）并打 error，不再构造非法表达式/抛 NPE。正常 DEPT/ALL/self+user 列语义不变。
- 单测：`DeptDataPermissionRuleTest` 12 条（新增 3 条：system_dept+null alias、无 deptId、无列跳过），全绿。
- 48085 live（zhangwei 真实令牌）：
  - `GET /system/user/simple-list` → HTTP 200 / code=0，返回本人（9506，dept 20004 大客户组）；
  - `GET /system/dept/simple-list` → 200 / code=0，仅本部门；
  - `GET /system/user/list-all-simple` → 200 / code=0，仅本人。
- `AccountUnlockService.resolveTenantId` 去掉 null→1 回退，改为 `Assert.notNull`；`AccountUnlockServiceLockTest` 14 条（新增无上下文 fail-fast）、CaptchaTest 5 条，全绿；正常锁定/解锁口径未改。

## 步骤 6 · 示例值与端点收紧

- 删除 `application.yaml` 注释中的 RSA 示例对；AES 默认值替换为环境变量占位；`ApiEncryptTest` 的默认 AES 字面量替换为测试专用值（全仓旧值 0 命中）。
- 新增 `application-prod.yaml`：springdoc 关闭、knife4j 关闭、Druid 关闭、Actuator 改私有 base-path 并 `exclude: "*"`；同时补 AI 向量自动配置排除（与 local 一致，否则 prod 启动 bean 冲突）。
- 新增 `ProdEndpointBlockFilter`（仅 `@Profile("prod")`）：对 `/doc.html`、`/swagger-ui*`、`/v3/api-docs*`、`/webjars/`、`/druid/`、`/actuator*` 直接 404。原因：Spring Security 对 `/*.html` 静态资源 permitAll，Knife4j 的 doc.html 会绕过认证；Actuator 根路径也不在业务前缀内。
- prod 验收（48085，`--spring.profiles.active=local,prod`；因仓库原本没有可独立启动的 prod 配置，数据库/微信/AI 等基础配置仍需 local 提供，hardening 项由 prod 覆盖）：`/v3/api-docs`、`/swagger-ui/index.html`、`/doc.html`、`/druid/index.html`、`/actuator`、`/actuator/health`、`/actuator/env` 全部 **HTTP 404**。
- local 回归（48085，local）：上述路径全部 **HTTP 200**（v3/api-docs、doc.html、druid/index.html、actuator/health、actuator/env），与现行一致。

## 新增项（步骤 0 清单之外发现）

1. **prod profile 实际不可独立启动**：仓库无 `application-prod.yaml`，且缺微信/AI 等基础配置，直接 `--spring.profiles.active=prod` 启动在 wxMpService/Qdrant 处失败。本批已补 `application-prod.yaml` 的硬化项与向量排除；完整 prod 环境变量清单（DB/Redis/微信等）建议由主审另列，不属本批“收紧”范围。
2. **`/doc.html` 静态资源绕过 Spring Security**：`/*.html` 被全局 permitAll，knife4j 生产开关只影响增强 UI，不阻断页面；已用 prod 专用过滤器 404。
3. **Actuator 根路径不受业务前缀保护**：security 链对 `/actuator/**` 实际放行（health 未登录 200），仅靠 `exposure` 不够；已用私有 base-path + 全排除 + 过滤器三重处理。
