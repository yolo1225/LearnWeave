package com.example.learnweave.content.config;

import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Configuration
public class IndexServiceSecurity {
    @Bean @Order(1)
    SecurityFilterChain indexInputSecurity(HttpSecurity http,IndexProperties config) throws Exception {
        // 仅此内部读取路径使用服务身份；不会豁免浏览器资料API的Cookie/CSRF检查。
        return http.securityMatcher("/internal/v1/index-inputs/**", "/internal/v1/source-processing-inputs/**",
                "/internal/v1/pdf-review-candidates/**").csrf(c->c.disable())
            .sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a->a.anyRequest().permitAll())
            .addFilterBefore(new OncePerRequestFilter(){
                @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException,IOException {
                    String auth=request.getHeader("Authorization");String expected="Bearer "+config.getServiceToken();
                    if(!config.isEnabled()||config.getServiceToken().length()<32||auth==null||!MessageDigest.isEqual(auth.getBytes(StandardCharsets.UTF_8),expected.getBytes(StandardCharsets.UTF_8))){
                        response.setStatus(401);response.setContentType("application/json");response.getWriter().write("{\"code\":\"SERVICE_AUTH_REQUIRED\"}");return;
                    }
                    chain.doFilter(request,response);
                }
            },AnonymousAuthenticationFilter.class).build();
    }
}
