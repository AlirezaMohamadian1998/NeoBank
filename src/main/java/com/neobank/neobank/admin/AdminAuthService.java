package com.neobank.neobank.admin;

import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.auth.JwtProperties;
import com.neobank.neobank.auth.LoginLockoutService;
import com.neobank.neobank.auth.TokenService;
import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AdminAuthService {

    // Its own manager, not a bean, so Customer sign-in never looks at Admins and Admin sign-in never at Customers
    private final AuthenticationManager authenticationManager;

    private final AdminCredentials adminCredentials;

    private final LoginLockoutService loginLockoutService;

    private final TokenService tokenService;

    private final JwtProperties jwtProperties;

    private final AuditLogService auditLogService;

    public AdminAuthService(
            AdminCredentials adminCredentials,
            PasswordEncoder passwordEncoder,
            LoginLockoutService loginLockoutService,
            TokenService tokenService,
            JwtProperties jwtProperties,
            AuditLogService auditLogService
    ) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(adminCredentials::loadAdmin);
        provider.setPasswordEncoder(passwordEncoder);
        this.authenticationManager = new ProviderManager(provider);
        this.adminCredentials = adminCredentials;
        this.loginLockoutService = loginLockoutService;
        this.tokenService = tokenService;
        this.jwtProperties = jwtProperties;
        this.auditLogService = auditLogService;
    }

    public Authentication authenticate(LoginRequest request) {
        String email = request.email().trim();

        if (loginLockoutService.secondsUntilAdminAllowed(email) > 0) {
            throw new LockedException("Account is temporarily locked");
        }

        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(email, request.password()));
        } catch (BadCredentialsException e) {
            String principalName = AdminCredentials.principalName(email);
            auditLogService.record(principalName, AuditEventType.SIGN_IN_FAILED, null, null);
            if (loginLockoutService.hasAdminReachedFailureLimit(email)) {
                auditLogService.record(principalName, AuditEventType.LOGIN_LOCKOUT_STARTED, null, null);
            }
            throw e;
        }
        loginLockoutService.clearAdminAttempts(email);
        return authentication;
    }

    public LoginResponse issueToken(LoginRequest request) {
        long passwordVersion = adminCredentials.passwordVersion(AdminCredentials.principalName(request.email().trim()));
        Authentication authentication = authenticate(request);
        String jwtToken = tokenService.generateAccessToken(authentication, passwordVersion);
        auditLogService.record(authentication.getName(), AuditEventType.SIGN_IN, null, null);

        return new LoginResponse(jwtToken, "Bearer", jwtProperties.accessTokenTtl().toSeconds());
    }
}
