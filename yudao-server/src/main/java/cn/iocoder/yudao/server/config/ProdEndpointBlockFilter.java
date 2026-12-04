package cn.iocoder.yudao.server.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 上线硬化：生产环境阻断运维/文档端点。
 *
 * 背景：Spring Security 对 `/*.html` 静态资源放行，导致 Knife4j 的 /doc.html 与
 * Actuator 等根路径绕过 anyRequest().authenticated()。这里在过滤器最前端按路径直接 404，
 * 仅 prod profile 生效；local/dev 不受影响。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@Profile("prod")
public class ProdEndpointBlockFilter extends OncePerRequestFilter {

    private static final String[] BLOCKED_PREFIXES = {
            "/doc.html", "/swagger-ui", "/swagger-ui.html", "/v3/api-docs",
            "/webjars/", "/druid/", "/actuator"
    };

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        for (String prefix : BLOCKED_PREFIXES) {
            if (path.equals(prefix) || path.startsWith(prefix)) {
                response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"code\":404,\"msg\":\"请求地址不存在\",\"data\":null}");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}