# L199 文件上行权限加固批进度

- 开工基线：远端 HEAD `bae6f5af`（双路批在途，L199 代码基于其后）；四模块实测 ERP 195、AI 159（L199 开工时）、MES 230、system 528，全部 F0/E0。
- 任务1：前端 `E:\xm\tuopu-ui` 检索 `upload / presigned-url / create` 调用点；核心为 `src/api/infra/file/index.ts` 与 `src/components/UploadFile/src/useUpload.ts`；39 个页面的 UploadFile/UploadImg/UploadImgs 组件，场景分头像、知识库文档、ERP 单据附件、MES 附件、编辑器图片/视频、邮件附件、系统表单/演示。`presigned-url + create` 仅在 `VITE_UPLOAD_TYPE=client` 时由 useUpload 调用。
- 任务2：FileController 三接口加独立权限串；菜单按钮行新增 13553/13554/13555（父 95）；SQL `l199-file-upload-permissions.sql`。
- 任务3：租户 1 全部 29 个持有菜单的角色授予三权限，共 87 条 role_menu；SQL `l199-file-upload-role-grants.sql`；备份 `backup-system-menu-rolemenu-l199-20261203.sql`。
- 任务4：presignPutUrl 目录白名单（avatar,attachment,knowledge,editor-default,editor-default-image,editor-default-video,erp,mes,mall），空/根/../URL 编码/反斜杠/绝对路径拒绝；新增错误码 1001003005；单测 `FilePresignedDirectoryTest`。
- 验证（48085，已停止）：999999 无角色三接口 403；zhangwei 上传 200；admin 上传/预签名/登记成功；非法目录 1001003005；合法 avatar 在临时切 master=28(MinIO) 时返回签名 URL，已恢复 master=4；头像/知识库/附件三场景上传均 200。
- 收尾：AI 164、ERP 195、MES 230、system 528；jar 396,107,352 B SHA-256 27c75487...；48082 未重启。