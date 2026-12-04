# AES / 文件下载签名 · 后端→前端交接说明（可推送版，不含密钥值）

- 生成日期：2026-12-04
- 后端状态：**已完成并验证自洽**；前端尚未切换
- 真实密钥值：只存在于两仓之外的本地未跟踪文件 `E:\xm\hardening-handoff.local`（不随本文件推送）

## 一、后端环境变量（变量名，值不写）

| 变量 | 用途 | 长度/算法 |
| --- | --- | --- |
| `YUDO_API_ENCRYPT_REQUEST_KEY` | API 加密：请求解密（前后端同值） | 32 位数字，AES |
| `YUDO_API_ENCRYPT_RESPONSE_KEY` | API 加密：响应加密（前后端同值） | 32 位数字，AES |
| `YUDO_FILE_DOWNLOAD_SIGN_SECRET` | L199 文件下载 URL 的 HMAC-SHA256 密钥 | 随机字符串 |

已通过 Windows 用户环境变量设置（`[Environment]::SetEnvironmentVariable(...,'User')`），新启动的进程生效。

## 二、前端需改的键（由前端硬化批执行）

以后端实际读取的配置为准，前端需把以下键值替换为 `hardening-handoff.local` 中的对应值：

- API 加密请求密钥：前端 `.env` 中与后端 `request-key` 对应的变量（常见名 `VITE_APP_API_ENCRYPT_REQUEST_KEY`，以前端仓库实际引用为准）
- API 加密响应密钥：前端 `.env` 中与后端 `response-key` 对应的变量（常见名 `VITE_APP_API_ENCRYPT_RESPONSE_KEY`）
- 前端加解密工具文件：`src/config/axios/service.ts`（或前端当前实际封装位置）中读取上述变量的位置

前端密钥随包发布、本就不是秘密；本次轮换的目的是**脱离芋道上游公开默认值**，不得对外宣称“轮换后能防解密/防伪造”。

## 三、切换顺序（必须照此执行）

1. **后端环境变量已设置**（本批完成，48085 已验证）。
2. **前端硬化批修改前端值**并自测（另批）。
3. **用户同时切换**：重启 48082 换新 jar + 重启前端 dev，两边同时使用新值。

### 醒目提醒

- **切换完成前，不要单独重启前端 dev，也不要单独换 48082 的 jar。**
  - 当前 48082 旧 jar 与用户日常前端进程内仍是旧值，恰好配套，日常使用不受影响。
  - 只重启一边会造成新旧密钥不配套，登录/接口加解密直接失败（表现为请求体解密异常或响应无法解开）。
- 48082 由用户本人决定何时换 jar；本批未重启、未替换 48082。
- 若需回滚：把双方同时切回旧值即可；旧值仍保留在历史配置/交接文件中，不在本推送文档里。

## 四、验证方式（后端已完成）

- 请求：构造 AES 加密登录 JSON + `X-Api-Encrypt` 头 → 后端解密成功、返回 token。
- 响应：`GET /infra/file/encrypt-probe`（仅超管）→ 返回 Base64 密文，用响应密钥解密为正常 JSON。
- 旧默认值全仓 grep = 0（含注释与测试字面量）。

## 五、文件下载签名（L199）运维提示

- 上传接口返回的下载 URL 已自带 `expire/tenant/sign`，无需前端额外处理。
- 签名默认有效期 365 天；到期后可用 `GET /infra/file/sign-url?configId=&path=`（需登录 + `infra:file:query` + 文件归属）换新。
- 裸 URL 仅在已登录（Bearer）时可用；未登录必须带有效签名。