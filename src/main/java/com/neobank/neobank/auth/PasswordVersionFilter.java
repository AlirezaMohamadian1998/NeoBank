package com.neobank.neobank.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Objects;

// Ends a session that logged in before the latest password change, or past its maximum lifetime; the request then goes on unauthenticated
@RequiredArgsConstructor
class PasswordVersionFilter extends OncePerRequestFilter {

    private final PasswordVersionService passwordVersionService;

    private final SessionService sessionService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (session != null && authentication != null && !(authentication instanceof AnonymousAuthenticationToken)) {
            // Sessions from before password versions existed have no attribute and count as version 0
            long sessionVersion = Objects.requireNonNullElse((Long) session.getAttribute(PasswordVersionService.SESSION_ATTRIBUTE), 0L);
            if (sessionVersion != passwordVersionService.currentVersion(authentication.getName())
                    || sessionService.hasOutlivedMaxLifetime(session)) {
                session.invalidate();
                SecurityContextHolder.clearContext();
            }
        }

        chain.doFilter(request, response);
    }
}
