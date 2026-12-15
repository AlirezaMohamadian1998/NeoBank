package com.neobank.neobank.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;


class TokenServiceTest {

    private static final String ISSUER = "neo-bank";
    private static final Duration ACCESS_TOKEN_TTL = Duration.ofMinutes(15);

    TokenService tokenService;
    JwtDecoder jwtDecoder;
    PasswordVersionService passwordVersionService;
    Instant fixedInstant;

    private static final String SECRET = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";

    @BeforeEach
    void setUp() {
        JwtProperties jwtProperties = new JwtProperties(ISSUER, ACCESS_TOKEN_TTL, SECRET);
        JwtConfig jwtConfig = new JwtConfig(jwtProperties);

        SecretKey secretKey = jwtConfig.jwtSecretKey();
        JwtEncoder jwtEncoder = jwtConfig.jwtEncoder(secretKey);
        passwordVersionService = mock(PasswordVersionService.class);
        jwtDecoder = jwtConfig.jwtDecoder(secretKey, passwordVersionService);

        fixedInstant = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Clock fixedClock = Clock.fixed(fixedInstant, Clock.systemUTC().getZone());

        tokenService = new TokenService(jwtProperties, jwtEncoder, fixedClock);
    }

    @Test
    void generateAccessTokenCreatesSignedJwtWithExpectedClaims() {
        Authentication authentication = new UsernamePasswordAuthenticationToken("customer@example.com", null, new ArrayList<>());

        given(passwordVersionService.currentVersion("customer@example.com")).willReturn(3L);

        String token = tokenService.generateAccessToken(authentication, 3);
        Jwt jwt = jwtDecoder.decode(token);

        assertThat(jwt.getTokenValue()).isNotEmpty();

        assertThat(jwt.getHeaders())
                .containsEntry("alg", "HS256")
                .containsEntry("typ", "JWT");

        assertThat(jwt.getClaims())
                .containsEntry(JwtClaimNames.ISS, ISSUER)
                .containsEntry(JwtClaimNames.SUB, "customer@example.com")
                .containsEntry(JwtClaimNames.IAT, fixedInstant)
                .containsEntry(JwtClaimNames.EXP, (fixedInstant.plus(ACCESS_TOKEN_TTL)))
                .containsEntry(TokenService.PASSWORD_VERSION_CLAIM, 3L)
                .containsKey(JwtClaimNames.JTI); // 1. Asserts the key exists in the claims map

        assertThat(jwt.getClaimAsString(JwtClaimNames.JTI)).isNotBlank();
    }

    @Test
    void generateAccessTokenRejectsNullAuthentication() {
        Authentication authentication = null;

        assertThatThrownBy(() -> tokenService.generateAccessToken(authentication, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Authentication is not authenticated.");
    }

    @Test
    void generateAccessTokenRejectsUnauthenticatedCredentials() {
        Authentication authentication = new UsernamePasswordAuthenticationToken("customer@example.com", "raw-password");

        assertThatThrownBy(() -> tokenService.generateAccessToken(authentication, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Authentication is not authenticated.");
    }

    @Test
    void aTokenFromBeforeTheLatestPasswordVersionIsRejected() {
        Authentication authentication = new UsernamePasswordAuthenticationToken("customer@example.com", null, new ArrayList<>());
        String token = tokenService.generateAccessToken(authentication, 0);

        given(passwordVersionService.currentVersion("customer@example.com")).willReturn(1L);

        assertThatThrownBy(() -> jwtDecoder.decode(token))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("Token was issued before the latest password change");
    }

    @Test
    void anExpiredTokenIsRejected() {
        Clock anHourAgo = Clock.fixed(fixedInstant.minus(Duration.ofHours(1)), Clock.systemUTC().getZone());
        String token = tokenServiceWith(ISSUER, SECRET, anHourAgo).generateAccessToken(authenticated(), 0);

        assertThatThrownBy(() -> jwtDecoder.decode(token))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void aTokenSignedWithAnotherSecretIsRejected() {
        String token = tokenServiceWith(ISSUER, "ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=", Clock.systemUTC())
                .generateAccessToken(authenticated(), 0);

        assertThatThrownBy(() -> jwtDecoder.decode(token))
                .isInstanceOf(BadJwtException.class)
                .hasMessageContaining("signature");
    }

    @Test
    void aTokenFromAnotherIssuerIsRejected() {
        String token = tokenServiceWith("another-bank", SECRET, Clock.systemUTC()).generateAccessToken(authenticated(), 0);

        assertThatThrownBy(() -> jwtDecoder.decode(token))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("iss");
    }

    @Test
    void startupRefusesASecretThatIsNotBase64() {
        JwtConfig jwtConfig = new JwtConfig(new JwtProperties(ISSUER, ACCESS_TOKEN_TTL, "not base64!"));

        assertThatThrownBy(jwtConfig::jwtSecretKey)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not a valid Base64 string");
    }

    @Test
    void startupRefusesASecretShorterThan32Bytes() {
        String shortSecret = Base64.getEncoder().encodeToString(new byte[31]);
        JwtConfig jwtConfig = new JwtConfig(new JwtProperties(ISSUER, ACCESS_TOKEN_TTL, shortSecret));

        assertThatThrownBy(jwtConfig::jwtSecretKey)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");
    }

    private TokenService tokenServiceWith(String issuer, String secret, Clock clock) {
        JwtProperties properties = new JwtProperties(issuer, ACCESS_TOKEN_TTL, secret);
        JwtConfig jwtConfig = new JwtConfig(properties);
        return new TokenService(properties, jwtConfig.jwtEncoder(jwtConfig.jwtSecretKey()), clock);
    }

    private Authentication authenticated() {
        return new UsernamePasswordAuthenticationToken("customer@example.com", null, new ArrayList<>());
    }
}
