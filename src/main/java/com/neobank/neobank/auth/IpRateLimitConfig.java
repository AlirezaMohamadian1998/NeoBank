package com.neobank.neobank.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
// Binds the properties itself, as @WebMvcTest slices skip the properties scan
@EnableConfigurationProperties(IpRateLimitProperties.class)
@RequiredArgsConstructor
public class IpRateLimitConfig implements WebMvcConfigurer {

    // Missing in @WebMvcTest slices, which load MVC configuration but no services
    private final ObjectProvider<IpRateLimitService> ipRateLimitService;

    private final IpRateLimitProperties properties;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        ipRateLimitService.ifAvailable(service -> {
            registry.addInterceptor(new IpRateLimitInterceptor(service, "login", properties.login()))
                    .addPathPatterns("/api/auth/login", "/api/auth/token", "/api/admin/auth/login", "/api/admin/auth/token");
            registry.addInterceptor(new IpRateLimitInterceptor(service, "registration", properties.registration()))
                    .addPathPatterns("/api/customers", "/api/customers/signup-completion");
            registry.addInterceptor(new IpRateLimitInterceptor(service, "password-reset", properties.passwordReset()))
                    .addPathPatterns("/api/auth/password-reset-requests", "/api/auth/password-reset");
        });
    }
}
