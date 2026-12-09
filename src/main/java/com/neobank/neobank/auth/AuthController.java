package com.neobank.neobank.auth;

import com.neobank.neobank.auth.dto.ForgotPasswordRequest;
import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import com.neobank.neobank.auth.dto.ResetPasswordRequest;
import com.neobank.neobank.auth.dto.SessionResponse;
import com.neobank.neobank.customer.CustomerService;
import com.neobank.neobank.mail.MailService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;

@Tag(name = "Authentication")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private static final int MAX_USER_AGENT_LENGTH = 255;

    private final AuthService authService;

    private final SessionService sessionService;

    private final PasswordVersionService passwordVersionService;

    private final SecurityContextRepository securityContextRepository;

    private final CsrfTokenRepository csrfTokenRepository;

    private final CustomerService customerService;

    private final LoginLockoutService loginLockoutService;

    private final MailService mailService;

    @SecurityRequirements
    @PostMapping("/password-reset-requests")
    public ResponseEntity<Void> requestPasswordReset(@RequestBody @Valid ForgotPasswordRequest request) {
        customerService.requestPasswordReset(request.email());
        return ResponseEntity.accepted().build();
    }

    @SecurityRequirements
    @PostMapping("/password-reset")
    public ResponseEntity<Void> resetPassword(@RequestBody @Valid ResetPasswordRequest request) {
        String email = customerService.resetPassword(request);
        // Bump only after the commit, like a password change: bumping earlier lets a login with the old password survive
        passwordVersionService.increment(email);
        sessionService.revokeOtherSessions(email, null);
        loginLockoutService.clearAttempts(email);
        mailService.sendPasswordChanged(email);

        return ResponseEntity.noContent().build();
    }

    @SecurityRequirements
    @PostMapping("/token")
    public ResponseEntity<LoginResponse> issueToken(@RequestBody @Valid LoginRequest request) {
        return new ResponseEntity<>(authService.issueToken(request), HttpStatus.OK);
    }

    @SecurityRequirements
    @PostMapping("/login")
    public ResponseEntity<Void> login(
            @RequestBody @Valid LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        // Read before the password check: if the password changes in between, this session gets the old version and is ended
        long passwordVersion = passwordVersionService.currentVersionForLoginEmail(request.email());
        Authentication authentication = authService.authenticate(request);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);

        HttpSession existingSession = httpRequest.getSession(false);
        // Runs before the id rotates: the store keeps the session under its old id until the response is sent
        sessionService.enforceSessionLimit(authentication.getName(), existingSession == null ? null : existingSession.getId());

        // A session from before the login must not carry over (session fixation)
        if (existingSession != null) {
            httpRequest.changeSessionId();
        }
        securityContextRepository.saveContext(context, httpRequest, httpResponse);
        httpRequest.getSession().setAttribute(PasswordVersionService.SESSION_ATTRIBUTE, passwordVersion);
        // Setting null removes a user agent left from an earlier login on the same session
        String userAgent = httpRequest.getHeader(HttpHeaders.USER_AGENT);
        httpRequest.getSession().setAttribute(
                SessionService.USER_AGENT_ATTRIBUTE,
                userAgent == null || userAgent.length() <= MAX_USER_AGENT_LENGTH ? userAgent : userAgent.substring(0, MAX_USER_AGENT_LENGTH)
        );
        csrfTokenRepository.saveToken(csrfTokenRepository.generateToken(httpRequest), httpRequest, httpResponse);

        return ResponseEntity.noContent().build();
    }

    @GetMapping("/sessions")
    public ResponseEntity<List<SessionResponse>> listSessions(Principal principal, HttpServletRequest httpRequest) {
        HttpSession session = httpRequest.getSession(false);
        return ResponseEntity.ok(sessionService.listSessions(principal.getName(), session == null ? null : session.getId()));
    }

    @DeleteMapping("/sessions/{id}")
    public ResponseEntity<Void> revokeSession(
            @PathVariable String id,
            Principal principal,
            HttpServletRequest httpRequest
    ) {
        HttpSession session = httpRequest.getSession(false);
        // Deleting the current session from the store would let the session filter save it again;
        // invalidating it ends it and clears the cookie
        if (session != null && SessionService.publicId(session.getId()).equals(id)) {
            session.invalidate();
        } else {
            sessionService.revokeSession(principal.getName(), id);
        }

        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/sessions")
    public ResponseEntity<Void> revokeOtherSessions(Principal principal, HttpServletRequest httpRequest) {
        HttpSession session = httpRequest.getSession(false);
        sessionService.revokeOtherSessions(principal.getName(), session == null ? null : session.getId());

        return ResponseEntity.noContent().build();
    }

    @SecurityRequirements
    @GetMapping("/csrf")
    public ResponseEntity<Void> csrf(@Parameter(hidden = true) CsrfToken csrfToken) {
        // The token is loaded lazily; reading it writes the XSRF-TOKEN cookie
        csrfToken.getToken();
        return ResponseEntity.noContent().build();
    }
}
