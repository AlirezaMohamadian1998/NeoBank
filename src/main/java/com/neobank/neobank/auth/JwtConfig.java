package com.neobank.neobank.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.util.Base64;

@Configuration
@RequiredArgsConstructor
public class JwtConfig {

    private final JwtProperties jwtProperties;

    @Bean
    public SecretKey jwtSecretKey() {

        byte[] decodedKeyBytes;
        try {
            decodedKeyBytes = Base64.getDecoder().decode(jwtProperties.secret());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Application failed to start: The configured JWT secret is not a valid Base64 string.", e);
        }

        if (decodedKeyBytes.length < 32) {
            throw new IllegalStateException("Application failed to start: The configured JWT secret must decode to at least 32 bytes for HMAC-SHA256.");
        }

        return new SecretKeySpec(decodedKeyBytes, "HmacSHA256");
    }

    @Bean
    public JwtEncoder jwtEncoder(SecretKey jwtSecretKey) {
        return NimbusJwtEncoder
                .withSecretKey(jwtSecretKey)
                .algorithm(MacAlgorithm.HS256)
                .build();
    }

    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtSecretKey, PasswordVersionService passwordVersionService) {

        NimbusJwtDecoder decoder =  NimbusJwtDecoder
                .withSecretKey(jwtSecretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();

        // Tokens from before password versions existed have no claim and count as version 0
        OAuth2TokenValidator<Jwt> passwordVersionValidator = jwt -> {
            Number tokenVersion = jwt.getClaim(TokenService.PASSWORD_VERSION_CLAIM);
            long version = tokenVersion == null ? 0 : tokenVersion.longValue();

            return version == passwordVersionService.currentVersion(jwt.getSubject())
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error(
                            OAuth2ErrorCodes.INVALID_TOKEN, "Token was issued before the latest password change", null));
        };

        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(jwtProperties.issuer()), passwordVersionValidator));
        return decoder;

    }

    // Reads the roles claim as authorities as they are (ROLE_ADMIN), instead of the default SCOPE_ prefixed scope claim
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authoritiesConverter = new JwtGrantedAuthoritiesConverter();
        authoritiesConverter.setAuthoritiesClaimName(TokenService.ROLES_CLAIM);
        authoritiesConverter.setAuthorityPrefix("");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authoritiesConverter);
        return converter;
    }
}
