package com.neobank.neobank.auth;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@ConfigurationProperties(prefix = "password-reset")
@Validated
public record PasswordResetProperties(
        @NotNull
        Duration linkTtl
) {}
