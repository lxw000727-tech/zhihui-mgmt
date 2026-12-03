# L199 文件上行权限加固批最终报告

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`，推送 `myhub snapshot:main`
- 开工基线：`bae6f5af`（双路检索批在途）；四模块实测 ERP 195、AI 159、MES 230、system 528，全部 F0/E0
- 本批提交：`cbe94e63`（任务2）、`d78fe66a`（任务3）、`5cd378af`（任务4）、报告提交见文末
- 验证实例：**48085**（已停止）。48083/48084 被既有进程占用，未操作；48082 未重启。
- 租户：仅租户 1；未写租户 100；未改任何账号密码。

## 一、任务 1：前端调用清单

前端仓库：`E:\xm\tuopu-ui`（有既有未提交 package 变更，只读检索，未修改前端）。

入口：
- `src/api/infra/file/index.ts`：`getFilePresignedUrl`（presigned-url）、`createFile`（create）、`updateFile`（upload）
- `src/components/UploadFile/src/useUpload.ts`：`VITE_UPLOAD_TYPE=client` 时先取 presigned-url → PUT 直传 → create 登记；否则走 upload
- 39 个页面/组件使用 `UploadFile / UploadImg / UploadImgs`；`Editor` 使用 `${directory}-image/-video`

| 接口 | 场景/页面（示例） | 涉及角色 |
| --- | --- | --- |
| upload / presigned-url / create（客户端模式） | 头像：`views/profile/components/UserAvatar.vue`（CropperAvatar → useUpload） | 所有已登录角色（29 个） |
| upload | 知识库文档：`views/ai/knowledge/document/form/UploadStep.vue` | super_admin（持有“知识库管理”5150） |
| upload | ERP 单据附件：销售订单/采购订单/出入库/收付款/发票/退货等 14 个表单（`views/erp/**`） | ERP 菜单 21 个角色（见下） |
| upload | MES 附件：`views/mes/md/item/MdProductSopForm.vue`、`MdProductSipForm.vue` | MES 菜单 18 个角色（见下） |
| upload（presigned/create 仅 client 模式） | 编辑器图片/视频：`components/Editor/src/Editor.vue`（ERP/MES/BPM/商城表单复用） | 使用编辑器的页面角色（ERP/MES/流程相关角色） |
| upload | 邮件附件：`views/system/mail/center/index.vue` | super_admin、gm_assistant、hr_staff（持有邮件中心 13488） |
| upload | 系统 OAuth2 客户端 Logo、演示页 | super_admin、sys_admin |
| upload | 商城图片（品牌/分类/SPU/文章/轮播等） | 租户 1 未启用商城菜单，无实际角色入口；代码组件存在 |

ERP 角色（21）：super_admin、gm、gm_assistant、sale_manager、sale_staff、sale_clerk、tech、plan_manager、plan_staff、pur_manager、pur_staff、qc_manager、wh_manager、wh_staff、ship_staff、fin_manager、fin_accountant、fin_cashier、fin_cost、viewer_audit、viewer_factory。

MES 角色（18）：super_admin、gm、gm_assistant、tech、plan_manager、plan_staff、pur_staff、prod_manager、prod_director、prod_leader、prod_operator、qc_manager、qc_inspector、wh_manager、wh_staff、fin_cost、viewer_audit、viewer_factory。

结论：
- 所有 39 个页面中，**服务端上传模式**（当前默认）都走 upload；presigned-url + create 只在 `VITE_UPLOAD_TYPE=client` 时由 useUpload 触发，仍属同一批基础附件场景。
- `create` 在本仓是 presigned 直传后的内部登记，没有独立页面；但按主审“三接口分开”决定，仍单设 `infra:file:create`。

## 二、任务 2：三接口独立权限串

`FileController.java`：
- `POST /infra/file/upload` → `@PreAuthorize("@ss.hasPermission('infra:file:upload')")`
- `GET /infra/file/presigned-url` → `@PreAuthorize("@ss.hasPermission('infra:file:presigned-url')")`
- `POST /infra/file/create` → `@PreAuthorize("@ss.hasPermission('infra:file:create')")`

注册方式：沿用 `infra:file:query/delete` 的菜单按钮行方式（`system_menu` type=3，父 95 文件列表）：
- 13553 文件上传 `infra:file:upload`
- 13554 文件预签名 `infra:file:presigned-url`
- 13555 文件登记 `infra:file:create`
- SQL：`out/overnight-work/l199-file-upload-permissions.sql`；已在本地库执行。

## 三、任务 3：租户 1 角色授予

- 授予范围：租户 1 全部 29 个持有至少一个菜单的角色，共 **87 条 role_menu**（29×3）。
- 角色清单：super_admin、sys_admin、gm、gm_assistant、sale_manager、sale_staff、sale_clerk、tech、plan_manager、plan_staff、pur_manager、pur_staff、prod_manager、prod_director、prod_leader、prod_operator、qc_manager、qc_inspector、wh_manager、wh_staff、ship_staff、fin_manager、fin_accountant、fin_cashier、fin_cost、hr_staff、ehs_staff、viewer_audit、viewer_factory。
- 不授清单：**无**。经 `system_role_menu` 核查，29 个角色均持有至少一个业务菜单（最少 ehs_staff 5 个、prod_operator 8 个），不存在“无任何业务菜单”的角色。
- SQL：`out/overnight-work/l199-file-upload-role-grants.sql`；执行前备份 `out/overnight-work/backup-system-menu-rolemenu-l199-20261203.sql`（592 KB）。
- 只动租户 1；未改其他权限串/角色/菜单。

## 四、任务 4：presigned-url 目录收口

- 实现：`FileServiceImpl.validatePresignedDirectory`（`FileServiceImpl.java:152`），`presignPutUrl` 先校验文件类型，再校验目录。
- 白名单：`yudao.file.presigned.allowed-directories`，默认
  `avatar,attachment,knowledge,editor-default,editor-default-image,editor-default-video,erp,mes,mall`
- 拦截：空值、`/`、`.`/`..` 段、`..` 任意位置、反斜杠、绝对路径、盘符 `:`、URL 编码（解码两次，含 `%2e%2e`/`%252e%252e`）一律拒绝；错误码 `FILE_DIRECTORY_NOT_ALLOWED = 1_001_003_005`。
- 单测：`FilePresignedDirectoryTest` 2 条（合法 3 例；非法 11 例全部拒绝）。
- 任务 5 下载接口未改：`GET /infra/file/{configId}/get/**` 仍 `@PermitAll + @TenantIgnore`，遗留见下。

## 五、验收实测（48085）

| 用例 | 结果 |
| --- | --- |
| 无角色身份 `test999999` 调 upload | `code=403` 没有该操作权限（HTTP 200） |
| 无角色身份调 presigned-url | `code=403` |
| 无角色身份调 create | `code=403` |
| 业务角色 zhangwei(9506, sale_staff) 调 upload | `code=0`，返回文件 URL |
| admin(9500) upload | `code=0` |
| admin presigned-url（合法 avatar） | `code=0`，返回 S3 预签名 URL（configId=28） |
| admin create | `code=0`，返回文件 id 2336 |
| admin presigned-url `../`、`/etc`、`other-dir`、`%2e%2e/etc` | 均 `code=1001003005` 文件目录不合法或不在允许范围 |
| 场景回归：头像 upload（directory=avatar） | `code=0` |
| 场景回归：知识库 upload（directory=knowledge） | `code=0` |
| 场景回归：附件 upload（directory=attachment） | `code=0` |
| `zhangwei` 上传后再越权测试 | 未受影响；角色授予生效 |

说明：合法 presigned-url 需要存储支持签名；当前主配置为 DB 存储（configId=4）不支持 presign。验证时临时把 master 切到 MinIO 配置 28，取得签名 URL 后已立即恢复 master=4/28=0，并在报告中留痕；48082 的 FileConfig 缓存未刷新，不受该临时切换影响。

## 六、测试回归

| 套件 | 本批收尾 | 开工基线 | 说明 |
| --- | --- | --- | --- |
| ERP | **195 F0/E0** | 195 | 0 |
| AI | **164 F0/E0/S85** | 159（L199 开工时） | +5 来自前置双路批；相对任务书写明的 146 累计 +18 |
| MES | **230 F0/E0** | 230 | 0 |
| system | **528 F0/E0/S8** | 528 | 0；E 恒 0 |

infra 模块：`FileServiceImplTest`、`FilePresignedDirectoryTest` 全绿；infra 全量中 `CodegenServiceImplTest`/`CodegenEngineUniappTest` 两条既有失败与本批无关（未改 codegen），未计入四模块口径。

## 七、改动清单

- 主代码：
  - `yudao-module-infra/.../controller/admin/file/FileController.java`（三接口 @PreAuthorize）
  - `yudao-module-infra/.../enums/ErrorCodeConstants.java`（目录错误码）
  - `yudao-module-infra/.../service/file/FileServiceImpl.java`（目录白名单 + 规范化）
  - `yudao-server/src/main/resources/application.yaml`（白名单配置）
- 测试：`FilePresignedDirectoryTest.java`
- SQL/备份：
  - `l199-file-upload-permissions.sql`
  - `l199-file-upload-role-grants.sql`
  - `backup-system-menu-rolemenu-l199-20261203.sql`
- 标准 jar：`yudao-server/target/yudao-server.jar`，396,107,352 字节，SHA-256 `27c75487dbe5493f9b8e2ef4999c32d39cda29a1434fc89258e5ba0a0a04c634`

## 八、遗留

1. **下载接口仍公开**：`GET /infra/file/{configId}/get/**` 为 `@PermitAll + @TenantIgnore`，本次未动；上公网前需改鉴权或签名 URL。
2. **client 模式前端未传 directory**：`UploadFile`/`UploadImg`/`UploadImgs` 默认 `directory=undefined`；若切换 `VITE_UPLOAD_TYPE=client`，presigned-url 会因空目录被拒（这是任务要求的严格口径）。当前默认服务端上传不受影响；上线 client 模式前需前端按白名单传目录（建议 `attachment`/`avatar`/`knowledge`）。
3. **白名单是静态配置**：新增业务目录需改 `yudao.file.presigned.allowed-directories` 并重启；未做热更新。
4. **缓存**：新增菜单/角色授权后，生产滚动发布需清 `menu_role_ids`/`permission_menu_id_list` 缓存或重启；本批临时实例为全新启动，验证不受缓存影响。
5. 48083/48084 被既有进程占用，本批使用 48085 并已停止；48082 未重启。