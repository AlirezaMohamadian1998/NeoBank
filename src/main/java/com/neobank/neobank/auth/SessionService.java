package com.neobank.neobank.auth;

import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.auth.dto.SessionResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SessionService {

    static final String USER_AGENT_ATTRIBUTE = "userAgent";

    static final String SIGNED_IN_AT_ATTRIBUTE = "signedInAt";

    private static final int MAX_USER_AGENT_LENGTH = 255;

    private final FindByIndexNameSessionRepository<? extends Session> sessionRepository;

    private final SessionProperties properties;

    private final SecurityContextRepository securityContextRepository;

    private final CsrfTokenRepository csrfTokenRepository;

    private final Clock clock;

    private final AuditLogService auditLogService;

    // passwordVersion is read before the password check: if the password changes in between, this session gets the old
    // version and is ended
    public void startSession(
            Authentication authentication,
            long passwordVersion,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);

        HttpSession existingSession = httpRequest.getSession(false);
        // Runs before the id rotates: the store keeps the session under its old id until the response is sent
        enforceSessionLimit(authentication.getName(), existingSession == null ? null : existingSession.getId());

        // A session from before the login must not carry over (session fixation)
        if (existingSession != null) {
            httpRequest.changeSessionId();
        }
        securityContextRepository.saveContext(context, httpRequest, httpResponse);
        httpRequest.getSession().setAttribute(PasswordVersionService.SESSION_ATTRIBUTE, passwordVersion);
        httpRequest.getSession().setAttribute(SIGNED_IN_AT_ATTRIBUTE, clock.instant());

        // Setting null removes a user agent left from an earlier login on the same session
        String userAgent = httpRequest.getHeader(HttpHeaders.USER_AGENT);
        httpRequest.getSession().setAttribute(
                USER_AGENT_ATTRIBUTE,
                userAgent == null || userAgent.length() <= MAX_USER_AGENT_LENGTH ? userAgent : userAgent.substring(0, MAX_USER_AGENT_LENGTH)
        );
        csrfTokenRepository.saveToken(csrfTokenRepository.generateToken(httpRequest), httpRequest, httpResponse);

        auditLogService.record(authentication.getName(), AuditEventType.SIGN_IN, AuditTargetType.SESSION, publicId(httpRequest.getSession().getId()));
    }

    // A LogoutHandler: runs before the session ends, so its id is still there
    public void recordSignOut(HttpServletRequest httpRequest, HttpServletResponse httpResponse, @Nullable Authentication authentication) {
        HttpSession session = httpRequest.getSession(false);
        if (authentication != null && session != null) {
            auditLogService.record(authentication.getName(), AuditEventType.SIGN_OUT, AuditTargetType.SESSION, publicId(session.getId()));
        }
    }

    // Sessions from before the lifetime existed have no sign-in time: they start counting at their next request
    public boolean hasOutlivedMaxLifetime(HttpSession session) {
        Instant signedInAt = (Instant) session.getAttribute(SIGNED_IN_AT_ATTRIBUTE);
        if (signedInAt == null) {
            session.setAttribute(SIGNED_IN_AT_ATTRIBUTE, clock.instant());
            return false;
        }
        return !clock.instant().isBefore(signedInAt.plus(properties.maxLifetime()));
    }

    public List<SessionResponse> listSessions(String email, @Nullable String currentSessionId) {
        return sessionRepository.findByPrincipalName(email).values().stream()
                .map(session -> new SessionResponse(
                        publicId(session.getId()),
                        session.getAttribute(USER_AGENT_ATTRIBUTE),
                        session.getCreationTime(),
                        session.getLastAccessedTime(),
                        session.getId().equals(currentSessionId)
                ))
                .sorted(Comparator.comparing(SessionResponse::current, Comparator.reverseOrder())
                        .thenComparing(SessionResponse::lastActiveAt, Comparator.reverseOrder()))
                .toList();
    }

    public void revokeSession(String email, String publicId) {
        String sessionId = sessionRepository.findByPrincipalName(email).keySet().stream()
                .filter(id -> publicId(id).equals(publicId))
                .findFirst()
                .orElseThrow(() -> new SessionNotFoundException("Session not found"));

        sessionRepository.deleteById(sessionId);
        auditLogService.record(email, AuditEventType.SESSION_REVOKED, AuditTargetType.SESSION, publicId);
    }

    public void revokeCurrentSession(String email, HttpSession session) {
        String publicId = publicId(session.getId());
        session.invalidate();
        auditLogService.record(email, AuditEventType.SESSION_REVOKED, AuditTargetType.SESSION, publicId);
    }

    public void revokeOtherSessions(String email, @Nullable String currentSessionId) {
        sessionRepository.findByPrincipalName(email).keySet().stream()
                .filter(id -> !id.equals(currentSessionId))
                .forEach(id -> {
                    sessionRepository.deleteById(id);
                    auditLogService.record(email, AuditEventType.SESSION_REVOKED, AuditTargetType.SESSION, publicId(id));
                });
    }

    // Keeps max - 1 sessions: the new login's session isn't saved yet and takes the last slot
    // shortcut: logins at the same moment can each add one session over the cap; the next login trims it back.
    // Add a per-customer lock if the cap must be exact
    public void enforceSessionLimit(String email, @Nullable String currentSessionId) {
        sessionRepository.findByPrincipalName(email).values().stream()
                .filter(session -> !session.getId().equals(currentSessionId))
                .sorted(Comparator.comparing(Session::getLastAccessedTime, Comparator.reverseOrder()))
                .skip(properties.maxPerCustomer() - 1)
                .forEach(session -> sessionRepository.deleteById(session.getId()));
    }

    // The raw id is the session cookie's value, so responses only ever carry its hash
    public static String publicId(String sessionId) {
        return LinkTokens.hash(sessionId);
    }
}
