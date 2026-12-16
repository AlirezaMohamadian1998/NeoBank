package com.neobank.neobank.auth;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@ConfigurationProperties(prefix = "security.session")
@Validated
public record SessionProperties(
        @Positive
        int maxPerCustomer,

        // A session ends this long after sign-in, even while it's in use
        @NotNull
        @DurationMin(minutes = 1)
        Duration maxLifetime
) {}
