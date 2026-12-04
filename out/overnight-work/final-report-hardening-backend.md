# 上线硬化批（后端）· 最终报告

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`
- 开工 HEAD：`fed04f2b`；收尾代码 HEAD：`c545b52f`
- 实测实例：**48085**（临时，已停）；用户实例 **48082 未动、未重启**；配额/单号故障实测使用本批自建 **6380**（已停），用户 **6379 全程未停、未写**
- 租户 100 零写入、零新建；所有测试素材仅租户 1
- 账号密码全部未改（用户 2026-12-04 拍板）

## 一、结论摘要

| 项 | 处置 | 实测 |
| --- | --- | --- |
| L199 下载鉴权 | 路线 B：HMAC 签名 URL + 登录双通道 + 归属校验 | 裸 URL 403、有效签名 200、篡改/过期/跨租户 403 |
| AI 配额 fail-open | 改 fail-closed，`1040004003` + ERROR/AUDIT 日志 | 正常/超限/写故障/恢复四组通过 |
| AES 生产默认值 | 环境变量注入 + 旧值清零 + 双份交接 | 加密请求登录成功、加密响应解密成功 |
| L213 单号计数器 | 取号前对齐库内当日 max（Lua 原子） | 三项探针全过，另抽出库/收款 |
| L214 simple-list 500 | 部门规则空条件回退本部门，不再 NPE | zhangwei 三个接口 200/code=0 |
| AccountUnlock fail-open | 去掉 null→1，改 fail-fast | 单测覆盖无租户上下文 |
| 端点收紧 | prod 关 Swagger/Knife4j/Druid/Actuator + 专用 404 过滤器 | prod 根路径全 404；local 全 200 |

**两道门禁：**
- **L213 探针（销售链有条件关项）：通过** —— 正常、计数压低、Redis 清空重启三种情况均不撞号，且接在库内 max 之后。
- **L214 zhangwei 复测：通过** —— `GET /system/user/simple-list` 返回 200/code=0；另抽查 dept/simple-list、user/list-all-simple 均 200。

## 二、步骤 0 清单与对账

完整清单见 `out/overnight-work/hardening-log.md` 步骤 0，摘要：

- **@PermitAll**：21 文件 / 58 处；除文件下载外均为登录前入口或外部回调（登录、验证码、租户查询、短信/支付回调、会员 App、分享令牌、Midjourney/LiveKit 回调），无需改。
- **fail-open**：配额 `AiChatQuotaService`、`AccountUnlockService.resolveTenantId` 两处实修；`PermissionGrantGuard`/`ProtectedAccountGuard`/`CrmPermissionAspect` 的系统调用放行属既定语义，保留。
- **默认/示例值**：AES 请求/响应密钥（在用配置但 enable=false）已轮换；RSA 示例对已删；`ApiEncryptTest` 默认字面量已换；DB 口令 123456、MP 字段加密口令按“只登记不动”处理。
- **端点暴露**：Swagger/Knife4j 在 base 默认开启（local/dev/prod 均继承）；Druid 仅 local/dev；Actuator local/dev 为 `*`、prod 原为默认 health/info，且发现根路径实际绕过认证。
- **下载公共场景**：logo/默认头像为前端静态资源，不走 L199；上传返回 URL 被 `<img>` 直引 → 选签名 URL。
- **单号生成**：唯一实现 `ErpNoRedisDAO`，12 前缀 / 16 调用点；仅 Redis 计数，无 DB 对齐。
- **权限归属**：见下节。

### ⑦ 权限归属表（只读核对）

| 动作 | 权限串 | 授权角色 |
| --- | --- | --- |
| 销售订单审核 | `erp:sale-order:update-status` | sale_manager、gm、super_admin |
| 销售出库审核 | `erp:sale-out:update-status` | wh_manager、gm、super_admin |
| 收款单审核 | `erp:finance-receipt:update-status` | fin_manager、gm、super_admin |
| 发运建单/装车/发运/签收/补录 | `erp:sale-shipment:create/load/ship/sign/update` | ship_staff、super_admin |
| 发运取消 | `erp:sale-shipment:cancel` | super_admin |

**结论**：职责分离成立——业务员/仓管/会计只有建单权，审核在经理/总经理角色；发运为 ship_staff 专岗。代走批“业务角色无审核权”属设计，不是缺陷。

**发运状态机**：`ship` 要求已装车(status=1)，`sign` 要求在途(status=2)；**“到达”(node 3) 是可选里程碑，签收不要求先登记到达**（`ErpSaleShipmentServiceImpl:341`），与代走批时间线 0→1→2→4 一致。待核项关闭。

## 三、七项处置与证据

### 1. L199 下载鉴权（路线 B）

- 新增 `FileDownloadSignService`：HMAC-SHA256，签名绑定 `configId|path|tenantId|expire`；密钥仅 `YUDO_FILE_DOWNLOAD_SIGN_SECRET`。
- `FileController`：签名优先；无签名须登录并按登录租户校验；归属用 `infra_file.creator → system_users.tenant_id`（表无 tenant_id 列）；新增 `GET /infra/file/sign-url`（`infra:file:query` + 归属校验）。
- 上传/直传回填的内部 URL 自动签名。
- 实测：未登录裸 URL 403；登录裸 URL 200；有效签名 200；篡改/过期 403；tenant100 有效签名访问 tenant1 文件 403「无权访问其他租户的文件」；登录 tenant1 + tenant100 签名 403「与当前租户不匹配」；上传返回 URL 已带签名且可下载。
- 租户 100 无既有文件素材，跨租户用例以“有效签名 + 跨租户”方式覆盖，**未向租户 100 写数据**。

### 2. AI 配额 fail-closed

- `AiChatQuotaService` Redis 异常：`ERROR + [AUDIT]` 日志并抛 `1040004003`；正常上限与 `1040004002` 不变。
- 实测四组：正常 code=0（计数 1）；key=200 → 1040004002；`maxmemory=1` 注入写失败 → **1040004003 + AUDIT 日志**；恢复后 code=0。
- 直接停 6380 时认证层（OAuth2 token Redis）先失败，请求返回 500 未到配额分支；已在日志如实记录，未把该现象冒充配额证据。

### 3. AES 轮换与交接

- 后端改环境变量占位（`YUDO_API_ENCRYPT_REQUEST_KEY` / `YUDO_API_ENCRYPT_RESPONSE_KEY`），`enable` 状态未动；示例 RSA 对删除。
- 48085 开加密实测：AES 加密登录成功；`/infra/file/encrypt-probe` 响应密文用响应密钥解开为正常 JSON。
- 旧默认 AES 值、示例 RSA 全仓 grep **0 命中**；真实值只在未跟踪的 `E:\xm\hardening-handoff.local`。
- 可推送交接：`out/overnight-work/aes-rotation-handoff.md`（只写变量名/键名/顺序）。
- **切换顺序**：① 后端环境变量已设 → ② 前端硬化批改前端值 → ③ 用户同时重启 48082（换新 jar）与前端 dev。**切换前不要单独重启前端或单独换 jar**。

### 4. L213 单号生成器

- `ErpNoRedisDAO.generate`：前缀→表固定映射查库内当日 `MAX(no)`（显式 tenant_id、deleted=0），Lua 原子“低于 max 先抬到 max 再 INCR”；格式/前缀/过期不变。
- **探针单列：正常 000006；计数压到 1 → 000007；清空重启 Redis → 000008；出库 000002、收款 000005。三项全过 = 销售链有条件关项关闭条件满足。**

### 5. L214 + AccountUnlock

- 部门规则：self 且无 user 列时回退本部门；无部门列/无 deptId 返回 null 并 error，不再构造非法表达式或 NPE；正常 DEPT/ALL/self 语义不变。
- 单测：DeptDataPermissionRuleTest 12 条全绿（+3）。
- live：zhangwei 的 simple-list / dept-simple-list / user-list-all-simple 均 200/code=0，仅见本人/本部门。
- AccountUnlock：`resolveTenantId` 改 `Assert.notNull`；LockTest 14 条（+1）、CaptchaTest 5 条全绿。

### 6. 示例值与端点收紧

- 删除 `application.yaml` 注释 RSA 示例对；AES 默认值清零。
- 新增 `application-prod.yaml`：springdoc/knife4j/Druid 关闭；Actuator 私有 base-path + 全部排除；补 AI 向量自动配置排除。
- 新增 `ProdEndpointBlockFilter`（仅 prod）：`/doc.html`、`/swagger-ui*`、`/v3/api-docs*`、`/webjars/`、`/druid/`、`/actuator*` 直接 404。原因：`/*.html` 被 Spring Security 全局 permitAll，Knife4j 页面会绕过认证；Actuator 根路径也不受业务前缀保护。
- prod 实测（48085，`local,prod`）：七条根路径全部 **404**；local 实测同一组全部 **200**，与现行一致。

## 四、新增项（背景 7 项之外）

1. **prod profile 原本不可独立启动**：无 `application-prod.yaml`，且缺微信/AI 等基础配置；直接用 prod 启动在 `wxMpService`/Qdrant 处失败。本批补齐硬化项与向量排除，但完整 prod 环境变量清单（DB/Redis/微信等）不在本批范围，建议主审另列。
2. **`/doc.html` 静态资源绕过认证**：已用 prod 过滤器 404。
3. **Actuator 根路径绕过认证**（未登录 `/actuator/health` 曾返回 200）：已用私有路径 + 全排除 + 过滤器处理。

## 五、回归

| 套件 | 基线 | 本批 | 差异 |
| --- | --- | --- | --- |
| ERP | 201 | **201 F0/E0** | 0 |
| AI | 175 (S85) | **175 F0/E0/S85** | 0 |
| MES | 230 | **230 F0/E0** | 0 |
| system | 533 | **534 F0/E0/S8** | +1（新增无租户上下文 fail-fast 单测） |
| framework data-permission | — | **12 F0/E0**（本批新增 3 条） | +3 |

## 六、新 jar

- 路径：`E:\xm\hardening-build\yudao-server\target\yudao-server.jar`（仓外 `git archive` 构建）
- 字节数：**396,194,062**
- SHA-256：**686904261463d025d3a5c983f8c7c1e814e2d619a1d80f765dfa794f2c63c9e3**
- 对应代码 HEAD：`c545b52f`

48082 何时换 jar 由用户决定，本批未重启、未替换。

## 七、残留清单（未删除，等主审裁）

| 类型 | 对象 |
| --- | --- |
| 销售订单 | 15117 / XSDD20261204000006、15118 / ...0007、15119 / ...0008（租户 1） |
| 销售出库 | 15611 / XSCK20261204000002 |
| 收款单 | 17047 / SKD20261204000005（未审核） |
| 文件 | infra_file id=2340（attachment/20261204/up.txt，租户 1） |
| AI 消息 | 对话 217 下测试消息（id 555/557 等） |
| Redis 6380 | 临时实例，验证后已停止；数据不持久化（save 关闭） |

## 八、未达标/需主审知悉

- 停整个 Redis 时无法取到“配额分支拒绝”的现场（认证先失败），故该组用写失败注入 + 单测双证据；未把 500 冒充 1040004003。
- prod 验收以 `local,prod` 叠加启动（hardening 项由 prod 覆盖，基础连接/第三方配置仍来自 local）；严格意义的纯 prod 环境部署清单需另批补齐。
- 文件下载签名默认 365 天；存储型旧 URL 未回填签名，未登录访问会 403（登录态仍可下），到期换新走 `sign-url`。此为签名 URL 方案的固有边界，已写入交接说明。
- 本批未宣称“已达上线标准”，达标与否由主审按证据裁定。