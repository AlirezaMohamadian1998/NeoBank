package com.neobank.neobank.shared.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

// Requests through the web app's proxy reach Tomcat with a public proxy's address. The secret proves the proxy sent
// them, and it replaces any X-Forwarded-For the visitor wrote, so the first address there is the visitor's
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class ClientIpFilter extends OncePerRequestFilter {

    public static final String SECRET_HEADER = "X-Proxy-Secret";

    private static final String FORWARDED_FOR_HEADER = "X-Forwarded-For";

    private final byte[] proxySecret;

    public ClientIpFilter(@Value("${security.proxy-secret}") String proxySecret) {
        this.proxySecret = proxySecret.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String forwardedFor = request.getHeader(FORWARDED_FOR_HEADER);
        if (forwardedFor == null || !isFromProxy(request)) {
            chain.doFilter(request, response);
            return;
        }

        String visitorIp = forwardedFor.split(",", 2)[0].trim();
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override
            public String getRemoteAddr() {
                return visitorIp;
            }
        }, response);
    }

    private boolean isFromProxy(HttpServletRequest request) {
        String secret = request.getHeader(SECRET_HEADER);
        return proxySecret.length > 0 && secret != null
                && MessageDigest.isEqual(proxySecret, secret.getBytes(StandardCharsets.UTF_8));
    }
}
