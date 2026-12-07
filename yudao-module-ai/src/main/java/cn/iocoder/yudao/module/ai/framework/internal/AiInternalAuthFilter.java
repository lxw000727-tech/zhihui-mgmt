package cn.iocoder.yudao.module.ai.framework.internal;

import cn.hutool.crypto.digest.HMac;
import cn.hutool.crypto.digest.HmacAlgorithm;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * 内部端点鉴权过滤器（阶段三第 9 部分，方案 A）。
 *
 * <p>校验三件套（缺一即 401，不回显期望值）：
 * <ol>
 *   <li>服务令牌 {@code X-Internal-Token}（常量时间比较）；</li>
 *   <li>HMAC-SHA256 签名 {@code X-Internal-Signature}，签名串为
 *       {@code tenantId \n userId \n expireAt \n requestId}；</li>
 *   <li>有效期 {@code X-Internal-Expire-At}（epoch 秒）在 [now-skew, now+ttl] 内。</li>
 * </ol>
 *
 * <p>通过后把 {@code LoginUser} 放进 SecurityContext（权限 {@code AI_INTERNAL}），
 * 并设置租户上下文；请求结束一律清理，避免线程复用串号。
 *
 * <p>这层是**强制校验**，不是放行：Security 链对该路径要求 {@code AI_INTERNAL} 权限，
 * 未通过本过滤器就没有该权限，请求到不了 Controller。
 *
 * @author 智慧管理平台
 */
@Slf4j
public class AiInternalAuthFilter extends OncePerRequestFilter {

    public static final String AUTHORITY = "AI_INTERNAL";
    private static final String H_TOKEN = "X-Internal-Token";
    private static final String H_SIGNATURE = "X-Internal-Signature";
    private static final String H_TENANT = "X-Internal-Tenant-Id";
    private static final String H_USER = "X-Internal-User-Id";
    private static final String H_EXPIRE = "X-Internal-Expire-At";
    private static final String H_REQUEST_ID = "X-Internal-Request-Id";

    private final AiInternalProperties properties;

    public AiInternalAuthFilter(AiInternalProperties properties) {
        this.properties = properties;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().contains("/ai/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (!properties.usable()) {
            // 未配置令牌：内部端点整体不可用（不降级为匿名访问）
            reject(response, "internal endpoint disabled");
            return;
        }
        String token = request.getHeader(H_TOKEN);
        String signature = request.getHeader(H_SIGNATURE);
        String tenantRaw = request.getHeader(H_TENANT);
        String userRaw = request.getHeader(H_USER);
        String expireRaw = request.getHeader(H_EXPIRE);
        String requestId = request.getHeader(H_REQUEST_ID);
        if (isBlank(token) || isBlank(signature) || isBlank(tenantRaw) || isBlank(userRaw)
                || isBlank(expireRaw) || isBlank(requestId)) {
            reject(response, "missing internal auth headers");
            return;
        }
        if (!constantTimeEquals(token, properties.getToken())) {
            reject(response, "bad token");
            return;
        }
        long tenantId;
        long userId;
        long expireAt;
        try {
            tenantId = Long.parseLong(tenantRaw.trim());
            userId = Long.parseLong(userRaw.trim());
            expireAt = Long.parseLong(expireRaw.trim());
        } catch (NumberFormatException ex) {
            reject(response, "bad numeric header");
            return;
        }
        long now = System.currentTimeMillis() / 1000L;
        if (expireAt < now - properties.getClockSkewSeconds()
                || expireAt > now + properties.getSignTtlSeconds() + properties.getClockSkewSeconds()) {
            reject(response, "signature expired");
            return;
        }
        String canonical = tenantId + "\n" + userId + "\n" + expireAt + "\n" + requestId;
        String expected = hmacHex(canonical, properties.getHmacSecret());
        if (!constantTimeEquals(signature.toLowerCase(), expected)) {
            reject(response, "bad signature");
            return;
        }
        // 通过：设置租户与登录态（供下游既有服务复用），请求结束清理
        Long previousTenant = TenantContextHolder.getTenantId();
        TenantContextHolder.setTenantId(tenantId);
        try {
            cn.iocoder.yudao.framework.security.core.LoginUser loginUser =
                    new cn.iocoder.yudao.framework.security.core.LoginUser();
            loginUser.setId(userId);
            loginUser.setTenantId(tenantId);
            loginUser.setUserType(cn.iocoder.yudao.framework.common.enums.UserTypeEnum.ADMIN.getValue());
            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    loginUser, null, List.of(new SimpleGrantedAuthority(AUTHORITY)));
            SecurityContextHolder.getContext().setAuthentication(authentication);
            log.debug("[internal-auth] tenant={} user={} requestId={} uri={}",
                    tenantId, userId, requestId, request.getRequestURI());
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
            TenantContextHolder.setTenantId(previousTenant);
        }
    }

    private void reject(HttpServletResponse response, String reason) throws IOException {
        log.warn("[internal-auth] 拒绝内部请求：{}", reason);
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":401,\"msg\":\"unauthorized\"}");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    static String hmacHex(String canonical, String secret) {
        HMac mac = new HMac(HmacAlgorithm.HmacSHA256, secret.getBytes(StandardCharsets.UTF_8));
        return mac.digestHex(canonical);
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

}