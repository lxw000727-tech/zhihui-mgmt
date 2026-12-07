package cn.iocoder.yudao.module.ai.framework.internal;

import jakarta.servlet.DispatcherType;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * 内部端点的独立 Security 链（阶段三第 9 部分，方案 A）。
 *
 * <p><b>为什么单独一条链</b>：内部端点不挂菜单、不走用户 token，也不使用 {@code permitAll}——
 * 它用 {@code securityMatcher} 独占路径，要求 {@code AI_INTERNAL} 权限，
 * 而该权限只由 {@link AiInternalAuthFilter} 在令牌 + HMAC 校验通过后授予。
 * 未通过校验的请求没有该权限，被 401 拦在 Controller 之前。
 *
 * <p>优先级 {@code @Order(1)}：先于主链匹配，互不影响。
 *
 * @author 智慧管理平台
 */
@Configuration
@EnableConfigurationProperties(AiInternalProperties.class)
public class AiInternalSecurityConfiguration {

    @Bean
    @Order(1)
    public SecurityFilterChain aiInternalFilterChain(HttpSecurity http, AiInternalProperties properties)
            throws Exception {
        http.securityMatcher("/admin-api/ai/internal/**")
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(c -> c.frameOptions(f -> f.disable()))
                .authorizeHttpRequests(c -> c
                        .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                        // 不是 permitAll：必须持有 AI_INTERNAL 权限（由下面的过滤器授予）
                        .anyRequest().hasAuthority(AiInternalAuthFilter.AUTHORITY))
                .addFilterBefore(new AiInternalAuthFilter(properties),
                        UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(c -> c.authenticationEntryPoint((request, response, ex) -> {
                    response.setStatus(401);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"code\":401,\"msg\":\"unauthorized\"}");
                }));
        return http.build();
    }

}