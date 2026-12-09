package com.neobank.neobank.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "A customer's sign-in details.")
public record LoginRequest(
        @Schema(description = "The email the customer signed up with.", example = "jane@example.com")
        @Email
        @NotBlank
        @Size(max = 254)
        String email,

        @Schema(description = "The customer's password.", example = "correct-horse-battery", format = "password")
        @NotBlank
        @Size(max = 128)
        String password
) {
}
