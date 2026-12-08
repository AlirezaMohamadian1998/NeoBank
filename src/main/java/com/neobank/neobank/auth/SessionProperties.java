package com.neobank.neobank.auth;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "security.session")
@Validated
public record SessionProperties(
        @Positive
        int maxPerCustomer
) {}
