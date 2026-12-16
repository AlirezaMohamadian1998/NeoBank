package com.neobank.neobank.auth;

import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.time.Duration;
import java.util.ArrayList;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    AuthenticationManager authenticationManager;

    @Mock
    TokenService tokenService;

    @Mock
    JwtProperties jwtProperties;

    @Mock
    LoginLockoutService loginLockoutService;

    @Mock
    PasswordVersionService passwordVersionService;

    @Mock
    private AuditLogService auditLogService;

    @InjectMocks
    AuthService authService;

    @Captor
    ArgumentCaptor<Authentication> authenticationCaptor;

    @Test
    void issueTokenAuthenticatesTrimmedEmailAndReturnsBearerToken() {
        LoginRequest request = new LoginRequest(" customer@example.com  ", "  raw-password  ");

        Authentication authentication = new UsernamePasswordAuthenticationToken(request.email(), null, new ArrayList<>());
        given(passwordVersionService.currentVersion("customer@example.com"))
                .willReturn(3L);

        given(loginLockoutService.secondsUntilAllowed("customer@example.com"))
                .willReturn(0L);

        given(authenticationManager.authenticate(any(Authentication.class)))
                .willReturn(authentication);

        given(tokenService.generateAccessToken(authentication, 3L))
                .willReturn("signed-jwt");

        given(jwtProperties.accessTokenTtl())
                .willReturn(Duration.ofMinutes(15));

        LoginResponse response = authService.issueToken(request);

        assertThat(response.accessToken())
                .isEqualTo("signed-jwt");

        assertThat(response.tokenType())
                .isEqualTo("Bearer");

        assertThat(response.expiresIn())
                .isEqualTo(900);

        verify(authenticationManager).authenticate(authenticationCaptor.capture());

        Authentication capturedAuthentication = authenticationCaptor.getValue();

        assertThat(capturedAuthentication.getPrincipal())
                .isEqualTo("customer@example.com");

        assertThat(capturedAuthentication.getCredentials())
                .isEqualTo("  raw-password  ");

        assertThat(capturedAuthentication.isAuthenticated())
                .isFalse();

        verify(tokenService).generateAccessToken(same(authentication), eq(3L));
        verify(loginLockoutService).clearAttempts("customer@example.com");
    }

    @Test
    void issueTokenDoesNotGenerateTokenWhenCredentialsAreInvalid() {
        LoginRequest request = new LoginRequest(" customer@example.com  ", "  raw-password  ");

        given(loginLockoutService.secondsUntilAllowed("customer@example.com"))
                .willReturn(0L);

        given(authenticationManager.authenticate(any(Authentication.class)))
                .willThrow(BadCredentialsException.class);

        assertThatThrownBy(() -> authService.issueToken(request))
                .isInstanceOf(BadCredentialsException.class);

        verifyNoInteractions(tokenService);
        verifyNoInteractions(jwtProperties);
        verify(loginLockoutService, never()).clearAttempts(any());
    }

    @Test
    void lockedAccountIsRejectedWithoutCheckingThePassword() {
        LoginRequest request = new LoginRequest("customer@example.com", "raw-password");

        given(loginLockoutService.secondsUntilAllowed("customer@example.com"))
                .willReturn(900L);

        assertThatThrownBy(() -> authService.authenticate(request))
                .isInstanceOf(LockedException.class);

        verifyNoInteractions(authenticationManager);
    }
}
