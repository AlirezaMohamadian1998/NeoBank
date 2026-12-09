package com.neobank.neobank.account.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Schema(description = "Closes a Deposit Account.")
public record AccountClosingRequest(
        @Schema(description = "The 14-digit number of another of the customer's accounts, to receive the balance.", example = "40281937465099")
        @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
        @NotBlank(message = "Payout account number cannot be blank")
        String payoutAccountNumber,

        @Schema(description = "An FX rate lock id from `POST /api/fx/rate-locks` with the closing account's currency as base. Only when the Payout Account has another currency.", example = "3f2c8a1e-5b7d-4c9e-8f1a-2b3c4d5e6f70")
        @Pattern(regexp = "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$",
                message = "Lock ID must be a valid UUID format"
        )
        String lockId
) {
}
