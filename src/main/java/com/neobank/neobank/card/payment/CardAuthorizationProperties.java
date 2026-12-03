package com.neobank.neobank.card.payment;

import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@ConfigurationProperties(prefix = "card-authorizations")
@Validated
public record CardAuthorizationProperties(
        @NotNull
        @DurationMin(minutes = 1)
        Duration holdDuration
) {}
