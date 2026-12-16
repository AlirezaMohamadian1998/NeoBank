package com.neobank.neobank.auth;

import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final AuthenticationManager authenticationManager;

    private final TokenService tokenService;

    private final JwtProperties jwtProperties;

    private final LoginLockoutService loginLockoutService;

    private final PasswordVersionService passwordVersionService;
    private final AuditLogService auditLogService;

    public Authentication authenticate(LoginRequest request) {
        String email = request.email().trim();
        String password = request.password();

        if (loginLockoutService.secondsUntilAllowed(email) > 0) {
            throw new LockedException("Account is temporarily locked");
        }

        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(email, password));
        } catch (BadCredentialsException e) {
            auditLogService.record(email, AuditEventType.SIGN_IN_FAILED, null, null);
            if (loginLockoutService.hasReachedFailureLimit(email)) {
                auditLogService.record(email, AuditEventType.LOGIN_LOCKOUT_STARTED, null, null);
            }
            throw e;
        }
        loginLockoutService.clearAttempts(email);
        return authentication;
    }

    public LoginResponse issueToken(LoginRequest request) {
        // Read before the password check, like the session login, so a change in between ends this token
        long passwordVersion = passwordVersionService.currentVersion(request.email().trim());
        Authentication authentication = authenticate(request);
        String jwtToken = tokenService.generateAccessToken(authentication, passwordVersion);
        auditLogService.record(authentication.getName(), AuditEventType.SIGN_IN, null, null);

        return new LoginResponse(jwtToken, "Bearer", jwtProperties.accessTokenTtl().toSeconds());
    }
}
