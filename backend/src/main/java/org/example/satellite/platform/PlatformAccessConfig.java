package org.example.satellite.platform;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class PlatformAccessConfig implements WebMvcConfigurer {
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                if ("OPTIONS".equals(request.getMethod())) return true;
                String path = request.getRequestURI().substring(request.getContextPath().length());
                boolean read = "GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
                if (!read && !"1".equals(request.getHeader("X-Satellite-Request"))) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "缺少请求标记");
                }
                if (path.equals("/api/auth/login") || path.equals("/api/auth/logout")) return true;
                PlatformSession user = PlatformSession.current(request);
                boolean allowed;
                if (path.startsWith("/api/commands") || path.startsWith("/api/fault-injection")) {
                    allowed = user.canCommand();
                } else if (path.startsWith("/api/simulation")) {
                    allowed = read || user.canOperateScene();
                } else if (path.startsWith("/api/containers")) {
                    allowed = read || user.admin();
                } else if (path.startsWith("/api/auth/accounts")) {
                    allowed = user.admin();
                } else if (path.startsWith("/api/ai")) {
                    allowed = true;
                } else {
                    allowed = read || !"viewer".equals(user.role());
                }
                if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "当前账号没有操作权限");
                return true;
            }
        }).addPathPatterns("/api/auth/**", "/api/commands/**", "/api/fault-injection/**",
                "/api/simulation/**", "/api/containers/**", "/api/telemetry/meta/custom-groups/**",
                "/api/telemetry/local/**", "/api/ai/**");
    }
}
