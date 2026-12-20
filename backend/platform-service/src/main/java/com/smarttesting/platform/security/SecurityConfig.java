package com.smarttesting.platform.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.config.annotation.method.configuration.EnableGlobalMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import javax.annotation.Resource;
import java.util.Arrays;
import java.util.List;

/**
 * Spring Security 配置
 * JWT 无状态认证，白名单路径放行
 */
@Configuration
@EnableWebSecurity
@EnableGlobalMethodSecurity(prePostEnabled = true)
public class SecurityConfig {

    @Lazy
    @Resource
    private JwtAuthenticationFilter jwtFilter;

    /**
     * CORS 允许来源，默认 *（支持 chrome-extension:// 等不固定源）。
     * 鉴权依赖 JWT Bearer，不启用 allowCredentials，无 Cookie 泄露面。
     */
    @Value("${security.cors.allowed-origin-patterns:*}")
    private String corsAllowedOriginPatterns;

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(Arrays.asList(corsAllowedOriginPatterns.split(",")));
        config.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type", "X-Requested-With"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable()) // API 无需 CSRF
            .cors(cors -> {}) // 启用 CORS（chrome 插件跨源直连平台）
            .headers(headers -> headers.frameOptions().sameOrigin())
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeRequests(auth -> auth
                // 白名单 — 无需认证
                .antMatchers("/api/platform/auth/login").permitAll()
                .antMatchers("/api/platform/auth/captcha").permitAll()
                // 登录页自助注册（注册 + 项目模糊搜索）免鉴权
                .antMatchers("/api/platform/auth/register").permitAll()
                .antMatchers("/api/platform/auth/register/**").permitAll()
                .antMatchers("/api/platform/callback/**").permitAll()
                .antMatchers("/api/platform/internal/reports/**").permitAll()
                .antMatchers("/api/platform/internal/caches/**").permitAll()
                .antMatchers("/api/platform/internal/scripts/**").permitAll()
                // 执行节点 agent 内部接口（心跳 / 长轮询 / 作业事件），在 Controller 内校验 X-Node-Token
                .antMatchers("/api/platform/internal/nodes/**").permitAll()
                // 执行引擎回传登录缓存内容，在 Controller 内校验 X-Report-Upload-Token
                .antMatchers("/api/platform/internal/login-caches/**").permitAll()
                .antMatchers("/api/platform/login-methods/*/cache-status").permitAll()
                .antMatchers(
                    "/doc.html",
                    "/favicon.ico",
                    "/webjars/**",
                    "/swagger-ui.html",
                    "/swagger-ui/**",
                    "/v3/api-docs",
                    "/v3/api-docs/**"
                ).permitAll()
                .antMatchers("/actuator/health").permitAll()
                // 其余所有接口需要认证
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
