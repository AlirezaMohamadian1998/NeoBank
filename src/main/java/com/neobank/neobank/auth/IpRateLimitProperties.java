package com.neobank.neobank.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@ConfigurationProperties(prefix = "security.ip-rate-limit")
@Validated
public record IpRateLimitProperties(
        @NotNull
        @Valid
        Limit login,

        @NotNull
        @Valid
        Limit registration,

        @NotNull
        @Valid
        Limit passwordReset
) {

    public record Limit(
            @Positive
            int maxRequests,

            @NotNull
            @DurationMin(seconds = 1)
            Duration window
    ) {}
}
