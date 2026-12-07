package com.neobank.neobank.auth;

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

    public Authentication authenticate(LoginRequest request) {
        String email = request.email().trim();
        String password = request.password();

        if (loginLockoutService.isLocked(email)) {
            throw new LockedException("Account is temporarily locked");
        }

        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(email, password)
            );
            loginLockoutService.recordSuccess(email);
            return authentication;
        } catch (BadCredentialsException e) {
            loginLockoutService.recordFailure(email);
            throw e;
        }
    }

    public LoginResponse issueToken(LoginRequest request) {
        String jwtToken = tokenService.generateAccessToken(authenticate(request));

        return new LoginResponse(jwtToken, "Bearer", jwtProperties.accessTokenTtl().toSeconds());
    }
}
