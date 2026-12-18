package com.neobank.neobank.application;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@ConfigurationProperties(prefix = "application")
@Validated
public record ApplicationProperties(
        @NotNull
        Duration validity
) {

    @AssertTrue(message = "application.validity must be positive")
    public boolean isValidityPositive() {
        return validity == null || validity.isPositive();
    }
}
