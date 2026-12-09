package com.neobank.neobank.customer;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@ConfigurationProperties(prefix = "signup")
@Validated
public record SignupProperties(
        @NotNull
        Duration linkTtl
) {}
