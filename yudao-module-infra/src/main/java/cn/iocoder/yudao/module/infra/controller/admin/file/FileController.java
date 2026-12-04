package cn.iocoder.yudao.module.infra.controller.admin.file;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.http.HttpUtils;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.aop.TenantIgnore;
import cn.iocoder.yudao.module.infra.controller.admin.file.vo.file.*;
import cn.iocoder.yudao.module.infra.dal.dataobject.file.FileDO;
import cn.iocoder.yudao.module.infra.service.file.FileDownloadSignService;
import cn.iocoder.yudao.module.infra.service.file.FileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Parameters;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.module.infra.framework.file.core.utils.FileTypeUtils.writeAttachment;

@Tag(name = "管理后台 - 文件存储")
@RestController
@RequestMapping("/infra/file")
@Validated
@Slf4j
public class FileController {

    @Resource
    private FileService fileService;
    @Resource
    private FileDownloadSignService fileDownloadSignService;

    @PostMapping("/upload")
    @Operation(summary = "上传文件", description = "模式一：后端上传文件")
    @PreAuthorize("@ss.hasPermission('infra:file:upload')")
    @Parameter(name = "file", description = "文件附件", required = true,
            schema = @Schema(type = "string", format = "binary"))
    public CommonResult<String> uploadFile(@Valid FileUploadReqVO uploadReqVO) throws Exception {
        MultipartFile file = uploadReqVO.getFile();
        byte[] content = IoUtil.readBytes(file.getInputStream());
        return success(fileService.createFile(content, file.getOriginalFilename(),
                uploadReqVO.getDirectory(), file.getContentType()));
    }

    @GetMapping("/presigned-url")
    @Operation(summary = "获取文件预签名地址（上传）", description = "模式二：前端上传文件：用于前端直接上传七牛、阿里云 OSS 等文件存储器")
    @PreAuthorize("@ss.hasPermission('infra:file:presigned-url')")
    @Parameters({
            @Parameter(name = "name", description = "文件名称", required = true),
            @Parameter(name = "directory", description = "文件目录")
    })
    public CommonResult<FilePresignedUrlRespVO> getFilePresignedUrl(
            @RequestParam("name") String name,
            @RequestParam(value = "directory", required = false) String directory) {
        return success(fileService.presignPutUrl(name, directory));
    }

    @PostMapping("/create")
    @Operation(summary = "创建文件", description = "模式二：前端上传文件：配合 presigned-url 接口，记录上传了上传的文件")
    @PreAuthorize("@ss.hasPermission('infra:file:create')")
    public CommonResult<Long> createFile(@Valid @RequestBody FileCreateReqVO createReqVO) {
        return success(fileService.createFile(createReqVO));
    }

    @GetMapping("/get")
    @Operation(summary = "获得文件")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('infra:file:query')")
    public CommonResult<FileRespVO> getFile(@RequestParam("id") Long id) {
        return success(BeanUtils.toBean(fileService.getFile(id), FileRespVO.class));
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除文件")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('infra:file:delete')")
    public CommonResult<Boolean> deleteFile(@RequestParam("id") Long id) throws Exception {
        fileService.deleteFile(id);
        return success(true);
    }

    @DeleteMapping("/delete-list")
    @Operation(summary = "批量删除文件")
    @Parameter(name = "ids", description = "编号列表", required = true)
    @PreAuthorize("@ss.hasPermission('infra:file:delete')")
    public CommonResult<Boolean> deleteFileList(@RequestParam("ids") List<Long> ids) throws Exception {
        fileService.deleteFileList(ids);
        return success(true);
    }

    @GetMapping("/{configId}/get/**")
    @PermitAll
    @TenantIgnore
    @Operation(summary = "下载文件", description = "上线硬化 L199：需有效签名 URL，或已登录且文件归属当前租户")
    @Parameter(name = "configId", description = "配置编号", required = true)
    public void getFileContent(HttpServletRequest request,
                               HttpServletResponse response,
                               @PathVariable("configId") Long configId) throws Exception {
        // 获取请求的路径
        String path = StrUtil.subAfter(request.getRequestURI(), "/get/", false);
        if (StrUtil.isEmpty(path)) {
            throw new IllegalArgumentException("结尾的 path 路径必须传递");
        }
        // 解码，解决中文、%、+ 等特殊字符路径的问题
        // https://gitee.com/zhijiantianya/ruoyi-vue-pro/pulls/807/
        // https://gitee.com/zhijiantianya/ruoyi-vue-pro/pulls/1432/
        path = HttpUtils.decodeUrlPath(path);

        // 1. 鉴权：签名优先；无签名则要求登录态，并按登录租户做归属校验
        Long tenantId;
        String sign = request.getParameter("sign");
        if (StrUtil.isNotBlank(sign)) {
            tenantId = fileDownloadSignService.verify(configId, path,
                    request.getParameter("expire"), request.getParameter("tenant"), sign);
            if (tenantId == null) {
                writeForbidden(response, "文件访问签名无效或已过期");
                return;
            }
            // 已登录用户不得复用其他租户的签名
            LoginUser loginUser = SecurityFrameworkUtils.getLoginUser();
            if (loginUser != null && !tenantId.equals(loginUser.getTenantId())) {
                writeForbidden(response, "文件访问签名与当前租户不匹配");
                return;
            }
            // 显式传入的租户头也必须与签名一致（防跨租户复用）
            String headerTenant = request.getHeader("tenant-id");
            if (StrUtil.isNotBlank(headerTenant) && !headerTenant.equals(String.valueOf(tenantId))) {
                writeForbidden(response, "文件访问签名与请求租户不匹配");
                return;
            }
        } else {
            LoginUser loginUser = SecurityFrameworkUtils.getLoginUser();
            if (loginUser == null) {
                writeForbidden(response, "文件下载需要登录或有效签名");
                return;
            }
            tenantId = loginUser.getTenantId();
        }

        // 2. 文件归属校验（infra_file 无 tenant_id，按 creator 反查所属租户）
        FileDO file = fileService.getFileByConfigIdAndPath(configId, path);
        if (file == null) {
            log.warn("[getFileContent][configId({}) path({}) 文件记录不存在]", configId, path);
            response.setStatus(HttpStatus.NOT_FOUND.value());
            return;
        }
        if (!fileDownloadSignService.isOwnedByTenant(file.getCreator(), tenantId)) {
            writeForbidden(response, "无权访问其他租户的文件");
            return;
        }

        // 3. 读取内容
        byte[] content = fileService.getFileContent(configId, path);
        if (content == null) {
            log.warn("[getFileContent][configId({}) path({}) 文件不存在]", configId, path);
            response.setStatus(HttpStatus.NOT_FOUND.value());
            return;
        }
        String filename = StrUtil.isNotEmpty(file.getName()) ? file.getName() : FileUtil.getName(path);
        writeAttachment(response, filename, content);
    }

    @GetMapping("/sign-url")
    @Operation(summary = "生成文件下载签名 URL", description = "上线硬化 L199：登录 + 文件归属校验后签发有时效的下载地址")
    @PreAuthorize("@ss.hasPermission('infra:file:query')")
    public CommonResult<String> signDownloadUrl(@RequestParam("configId") Long configId,
                                                @RequestParam("path") String path) {
        FileDO file = fileService.getFileByConfigIdAndPath(configId, path);
        if (file == null) {
            throw new IllegalArgumentException("文件不存在");
        }
        LoginUser loginUser = SecurityFrameworkUtils.getLoginUser();
        Long tenantId = loginUser != null ? loginUser.getTenantId() : null;
        if (!fileDownloadSignService.isOwnedByTenant(file.getCreator(), tenantId)) {
            throw new IllegalArgumentException("无权访问其他租户的文件");
        }
        String query = fileDownloadSignService.buildSignatureQuery(configId, path, tenantId);
        return success("/admin-api/infra/file/" + configId + "/get/" + HttpUtils.encodeUrlPath(path) + "?" + query);
    }

    private void writeForbidden(HttpServletResponse response, String message) throws Exception {
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":403,\"msg\":\"" + message + "\",\"data\":null}");
    }

    /**
     * 上线硬化自检探针：仅超管可调，响应强制走 API 加密。
     * 用于在切换前后验证「请求加密→后端解密→响应加密→客户端解密」链路，无业务数据。
     */
    @GetMapping("/encrypt-probe")
    @Operation(summary = "API 加密自检探针", description = "仅用于上线加解密链路验证，返回固定内容")
    @PreAuthorize("@ss.hasPermission('infra:file:query')")
    @cn.iocoder.yudao.framework.encrypt.core.annotation.ApiEncrypt(response = true)
    public CommonResult<java.util.Map<String, Object>> encryptProbe() {
        return success(java.util.Map.of("ok", true, "probe", "hardening-20261204"));
    }

    @GetMapping("/page")
    @Operation(summary = "获得文件分页")
    @PreAuthorize("@ss.hasPermission('infra:file:query')")
    public CommonResult<PageResult<FileRespVO>> getFilePage(@Valid FilePageReqVO pageVO) {
        PageResult<FileDO> pageResult = fileService.getFilePage(pageVO);
        return success(BeanUtils.toBean(pageResult, FileRespVO.class));
    }

}
