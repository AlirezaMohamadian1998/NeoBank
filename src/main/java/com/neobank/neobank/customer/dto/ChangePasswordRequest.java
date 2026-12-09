package com.neobank.neobank.customer.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Changes the signed-in customer's password.")
public record ChangePasswordRequest(
        @Schema(description = "The password the customer has now.", example = "correct-horse-battery", format = "password")
        @NotBlank
        @Size(max = 128)
        String currentPassword,

        @Schema(description = "The new password; it must differ from the current one.", example = "a-new-long-password", format = "password")
        @NotBlank
        @Size(min = 12, max = 128)
        String newPassword
) {
}
