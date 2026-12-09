package com.neobank.neobank.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@RequiredArgsConstructor
public class IpRateLimitInterceptor implements HandlerInterceptor {

    private final IpRateLimitService ipRateLimitService;

    private final String counter;

    private final IpRateLimitProperties.Limit limit;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // Path patterns match any method
        if (!HttpMethod.POST.matches(request.getMethod())) {
            return true;
        }
        long secondsUntilAllowed = ipRateLimitService.secondsUntilAllowed(counter, limit, request.getRemoteAddr());
        if (secondsUntilAllowed > 0) {
            throw new TooManyRequestsException(secondsUntilAllowed);
        }
        return true;
    }
}
