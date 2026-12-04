package cn.iocoder.yudao.module.infra.service.file;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

/**
 * L199 上线硬化：文件下载签名。
 *
 * 背景：`GET /infra/file/{configId}/get/**` 原来 @PermitAll + @TenantIgnore，知道路径即可下载；
 * 该 URL 又被上传接口直接返回、被 `<img>` 引用，无法简单改成 Bearer 鉴权。故改为签名 URL：
 * - 签名内容：v1|configId|path|tenantId|expireEpochSecond，HMAC-SHA256；
 * - 裸 URL（无签名）仅在已登录时允许，并按登录租户做归属校验；
 * - 签名绑定租户，跨租户复用被拒；过期/篡改被拒；密钥只从环境变量读取，缺失时签名/验签均失败（fail-closed）。
 */
@Slf4j
@Service
public class FileDownloadSignService {

    private static final String HMAC_ALG = "HmacSHA256";
    private static final String VERSION = "v1";

    @Value("${yudao.file.download.sign-secret:}")
    private String signSecret;

    /** 签名有效期（秒），默认 365 天；存储型 URL 到期后可通过 /infra/file/sign-url 换新 */
    @Value("${yudao.file.download.sign-expire-seconds:31536000}")
    private long signExpireSeconds;

    @Resource
    private JdbcTemplate jdbcTemplate;

    public boolean isConfigured() {
        return StrUtil.isNotBlank(signSecret);
    }

    /**
     * 生成签名参数串（不含 ?）：expire=..&tenant=..&sign=..
     */
    public String buildSignatureQuery(Long configId, String path, Long tenantId) {
        if (!isConfigured()) {
            throw new IllegalStateException("文件下载签名密钥未配置（YUDO_FILE_DOWNLOAD_SIGN_SECRET）");
        }
        if (configId == null || StrUtil.isBlank(path) || tenantId == null) {
            throw new IllegalArgumentException("签名参数不完整");
        }
        long expire = Instant.now().getEpochSecond() + signExpireSeconds;
        String sign = hmac(configId, path, tenantId, expire);
        return "expire=" + expire + "&tenant=" + tenantId + "&sign=" + sign;
    }

    /**
     * 给内部下载 URL 追加签名；非本接口 URL（如 S3 公网地址）原样返回。
     */
    public String signUrlIfInternal(String url, Long configId, String path) {
        if (StrUtil.isBlank(url) || configId == null) {
            return url;
        }
        if (!url.contains("/admin-api/infra/file/" + configId + "/get/")) {
            return url;
        }
        Long tenantId = TenantContextHolder.getTenantId();
        if (tenantId == null) {
            log.warn("[signUrlIfInternal][无租户上下文，跳过签名] configId({}) path({})", configId, path);
            return url;
        }
        String query = buildSignatureQuery(configId, path, tenantId);
        return url + (url.contains("?") ? "&" : "?") + query;
    }

    /**
     * 校验签名并返回签名内绑定的租户；失败返回 null（调用方统一 403）。
     */
    public Long verify(Long configId, String path, String expireStr, String tenantStr, String sign) {
        if (!isConfigured() || StrUtil.hasBlank(expireStr, tenantStr, sign)) {
            return null;
        }
        long expire;
        long tenantId;
        try {
            expire = Long.parseLong(expireStr);
            tenantId = Long.parseLong(tenantStr);
        } catch (NumberFormatException ex) {
            return null;
        }
        if (expire < Instant.now().getEpochSecond()) {
            log.warn("[verify][文件下载签名已过期] configId({}) path({}) expire({})", configId, path, expire);
            return null;
        }
        String expected = hmac(configId, path, tenantId, expire);
        // 常量时间比较，避免时序侧信道
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), sign.getBytes(StandardCharsets.UTF_8))) {
            return null;
        }
        return tenantId;
    }

    /**
     * 文件归属校验：infra_file 无 tenant_id 列，用 creator 反查 system_users.tenant_id。
     * creator 为空/查不到时按系统租户 1 处理（仅允许租户 1 访问）；跨租户一律拒绝。
     */
    public boolean isOwnedByTenant(String creator, Long tenantId) {
        if (tenantId == null) {
            return false;
        }
        Long creatorId = parseLong(creator);
        if (creatorId == null) {
            return tenantId == 1L;
        }
        java.util.List<Long> tenants = jdbcTemplate.queryForList(
                "SELECT tenant_id FROM system_users WHERE id = ? AND deleted = 0", Long.class, creatorId);
        Long creatorTenant = tenants.isEmpty() ? null : tenants.get(0);
        if (creatorTenant == null) {
            return tenantId == 1L;
        }
        return creatorTenant.equals(tenantId);
    }

    private String hmac(Long configId, String path, Long tenantId, long expire) {
        String data = VERSION + "|" + configId + "|" + path + "|" + tenantId + "|" + expire;
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(signSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALG));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("文件下载签名计算失败", ex);
        }
    }

    private Long parseLong(String value) {
        if (StrUtil.isBlank(value)) {
            return null;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}