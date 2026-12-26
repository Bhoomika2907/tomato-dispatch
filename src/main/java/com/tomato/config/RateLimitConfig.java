package com.tomato.config;

import com.tomato.security.AuthUser;
import com.tomato.security.RateLimiter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

// A general limit for every logged-in user. Login and support have their own, stricter limits.
@Configuration
@RequiredArgsConstructor
public class RateLimitConfig implements WebMvcConfigurer {

    // 20 a second: far above a real app, low enough to stop a runaway script.
    private static final int REQUESTS_PER_MINUTE = 1200;

    private final RateLimiter rateLimiter;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                Authentication login = SecurityContextHolder.getContext().getAuthentication();
                boolean firstPass = request.getDispatcherType() == DispatcherType.REQUEST;
                if (firstPass && login != null && login.getPrincipal() instanceof AuthUser user) {
                    rateLimiter.check("api", user.id(), REQUESTS_PER_MINUTE);
                }
                return true;
            }
        }).addPathPatterns("/api/**");
    }
}
