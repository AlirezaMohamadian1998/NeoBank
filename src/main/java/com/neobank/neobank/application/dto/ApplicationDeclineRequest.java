package com.neobank.neobank.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Declines an Application.")
public record ApplicationDeclineRequest(
        @Schema(description = "Why it is declined, in words the customer reads; at most 500 characters.", example = "Your income is too low for this Credit Limit.")
        @NotBlank(message = "Reason cannot be blank")
        @Size(max = 500, message = "Reason must be at most 500 characters")
        String reason
) {
}
