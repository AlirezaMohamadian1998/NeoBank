package com.neobank.neobank.creditaccount.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

@Schema(description = "A Repayment into a Credit Account.")
public record CreditAccountRepaymentRequest(
        @Schema(description = "The 14-digit number of the customer's Current Account to pay from.", example = "40281937465012")
        @NotNull(message = "Source account number cannot be null")
        @Pattern(regexp = "\\d{14}", message = "Account number must be 14 digits")
        String sourceAccountNumber,

        @Schema(description = "The amount to repay, in the Credit Account's currency, with at most 2 decimals; at most what is owed.", example = "200.00")
        @Positive(message = "Amount must be a positive number")
        @NotNull(message = "Amount cannot be null")
        @Digits(integer = 17, fraction = 2, message = "Amount must be a valid decimal number")
        BigDecimal amount,

        @Schema(description = "An FX rate lock id from `POST /api/fx/rate-locks` with the Credit Account's currency as base. Only when the Current Account has another currency.", example = "3f2c8a1e-5b7d-4c9e-8f1a-2b3c4d5e6f70")
        @Pattern(regexp = "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$",
                message = "Lock ID must be a valid UUID format"
        )
        String lockId
) {
}
