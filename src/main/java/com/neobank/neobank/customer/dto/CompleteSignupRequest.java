package com.neobank.neobank.customer.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Finishes Signup with a Signup Link.")
public record CompleteSignupRequest(
        @Schema(description = "The token from the Signup Link in the email.", example = "Xr9vQm2LkP0aTz7bNc4dEf6gHi8jKl1m")
        @NotBlank
        @Size(max = 100)
        String token,

        @Schema(description = "The password to sign in with.", example = "correct-horse-battery", format = "password")
        @NotBlank
        @Size(min = 12, max = 128)
        String password,

        @Schema(description = "The customer's full name. Surrounding spaces are removed.", example = "Jane Doe")
        @NotBlank
        @Size(max = 120)
        String fullName
) {}
