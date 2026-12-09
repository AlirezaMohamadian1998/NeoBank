package com.neobank.neobank.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Asks for a Reset Link.")
public record ForgotPasswordRequest(
        @Schema(description = "The email the customer signed up with.", example = "jane@example.com")
        @NotBlank
        @Email
        @Size(max = 254)
        String email
) {}
