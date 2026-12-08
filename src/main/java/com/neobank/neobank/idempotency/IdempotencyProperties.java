package com.neobank.neobank.idempotency;

import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@ConfigurationProperties(prefix = "idempotency")
@Validated
public record IdempotencyProperties(
        @NotNull
        @DurationMin(hours = 1)
        Duration retention
) {}
