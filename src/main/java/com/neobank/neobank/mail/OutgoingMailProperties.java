package com.neobank.neobank.mail;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.URL;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@ConfigurationProperties(prefix = "mail")
@Validated
public record OutgoingMailProperties(
        @NotBlank
        @Email
        String from,

        // The web app's address, which mail links open
        @NotBlank
        @URL
        String frontendBaseUrl,

        // How long an address gets no further signup or reset mail, so nobody can flood someone's inbox
        @NotNull
        @DurationMin(seconds = 1)
        Duration cooldown
) {}
