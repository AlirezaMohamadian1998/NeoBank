package com.neobank.neobank.outbox;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@ConfigurationProperties(prefix = "outbox")
@Validated
public record OutboxProperties(
        @Min(1)
        int publishBatchSize,

        @NotNull
        @DurationMin(hours = 1)
        Duration retention
) {}
