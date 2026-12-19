package com.neobank.neobank.inbox;

import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@ConfigurationProperties(prefix = "inbox")
@Validated
public record InboxProperties(
        @NotNull
        @DurationMin(days = 1)
        Duration retention
) {}
