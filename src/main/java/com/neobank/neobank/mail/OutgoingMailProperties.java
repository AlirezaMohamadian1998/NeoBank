package com.neobank.neobank.mail;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.URL;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "mail")
@Validated
public record OutgoingMailProperties(
        @NotBlank
        @Email
        String from,

        // The web app's address, which mail links open
        @NotBlank
        @URL
        String frontendBaseUrl
) {}
