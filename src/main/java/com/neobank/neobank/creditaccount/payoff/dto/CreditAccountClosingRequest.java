package com.neobank.neobank.creditaccount.payoff.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

@Schema(description = "Pays off and closes a Credit Account.")
public record CreditAccountClosingRequest(
        @NotNull(message = "Quote ID cannot be null")
        @Schema(description = "The `quoteId` of a Payoff Quote from today, made since the balance last changed.", example = "6b1d9e2f-0a3c-4e5b-9d7f-1a2b3c4d5e6f")
        @Pattern(regexp = "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$",
                message = "Quote ID must be a valid UUID format"
        )
        String quoteId,

        @Schema(description = "The 14-digit number of the customer's Current Account that pays off the Credit Account, or receives its credit balance, and later refunds.", example = "40281937465012")
        @NotNull(message = "Payoff account number cannot be null")
        @Pattern(regexp = "\\d{14}", message = "Account number must be 14 digits")
        String payoffAccountNumber,

        @Schema(description = "An FX rate lock id from `POST /api/fx/rate-locks` with the Credit Account's currency as base. Only when the Current Account has another currency.", example = "3f2c8a1e-5b7d-4c9e-8f1a-2b3c4d5e6f70")
        @Pattern(regexp = "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$",
                message = "Lock ID must be a valid UUID format"
        )
        String lockId
) {
}
