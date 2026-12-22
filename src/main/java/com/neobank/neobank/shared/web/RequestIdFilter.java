package com.neobank.neobank.shared.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

// Runs before every other filter, so requests that security refuses get an id and a log line too
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";

    private static final String MDC_KEY = "requestId";

    // The caller's id is written to the log, so it must not be able to forge log lines
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String callerId = request.getHeader(HEADER);
        String requestId = callerId != null && SAFE_ID.matcher(callerId).matches() ? callerId : UUID.randomUUID().toString();
        long startedAt = System.nanoTime();
        boolean completed = false;

        MDC.put(MDC_KEY, requestId);
        response.setHeader(HEADER, requestId);
        try {
            chain.doFilter(request, response);
            completed = true;
        } finally {
            // The server turns an exception that gets this far into a 500, but only after this filter
            logRequest(request, completed ? response.getStatus() : HttpServletResponse.SC_INTERNAL_SERVER_ERROR, startedAt);
            MDC.remove(MDC_KEY);
        }
    }

    private static void logRequest(HttpServletRequest request, int status, long startedAt) {
        // Render calls the health probes every few seconds
        if (request.getRequestURI().startsWith("/actuator/health")) {
            return;
        }
        // Without the query string, which can hold emails
        log.info("{} {} {} {} ms", request.getMethod(), request.getRequestURI(), status,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
    }
}
