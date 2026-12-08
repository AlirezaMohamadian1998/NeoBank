package com.neobank.neobank.auth;

import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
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

    public Authentication authenticate(LoginRequest request) {
        String email = request.email().trim();
        String password = request.password();

        if (!loginLockoutService.tryReserveAttempt(email)) {
            throw new LockedException("Account is temporarily locked");
        }

        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(email, password)
        );
        loginLockoutService.clearAttempts(email);
        return authentication;
    }

    public LoginResponse issueToken(LoginRequest request) {
        // Read before the password check, like the session login, so a change in between ends this token
        long passwordVersion = passwordVersionService.currentVersionForLoginEmail(request.email());
        String jwtToken = tokenService.generateAccessToken(authenticate(request), passwordVersion);

        return new LoginResponse(jwtToken, "Bearer", jwtProperties.accessTokenTtl().toSeconds());
    }
}
