package com.neobank.neobank.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Sets a new password with a Reset Link.")
public record ResetPasswordRequest(
        @Schema(description = "The token from the Reset Link in the email.", example = "Xr9vQm2LkP0aTz7bNc4dEf6gHi8jKl1m")
        @NotBlank
        @Size(max = 100)
        String token,

        @Schema(description = "The new password.", example = "a-new-long-password", format = "password")
        @NotBlank
        @Size(min = 12, max = 128)
        String newPassword
) {}
