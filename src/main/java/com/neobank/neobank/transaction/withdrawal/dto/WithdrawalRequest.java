package com.neobank.neobank.transaction.withdrawal.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;

@Schema(description = "Takes money out of a Deposit Account.")
public record WithdrawalRequest(
        @Schema(description = "The amount, in `requestedCurrency`, with at most 2 decimals.", example = "100.00")
        @Positive(message = "Amount must be a positive number")
        @NotNull(message = "Amount cannot be null")
        @Digits(integer = 17, fraction = 2, message = "Amount must be a valid decimal number")
        BigDecimal amount,

        @Schema(description = "A note shown on the transaction; optional.", example = "Cash")
        @Size(max = 255, message = "Note must not exceed 255 characters")
        String note,

        @Schema(description = "The currency of `amount`. When it differs from the account's currency, `lockId` is required.")
        @NotNull(message = "Currency must not be null")
        CurrencyCode requestedCurrency,

        @Schema(description = "An FX rate lock id from `POST /api/fx/rate-locks` with `requestedCurrency` as base. Only for a withdrawal in another currency.", example = "3f2c8a1e-5b7d-4c9e-8f1a-2b3c4d5e6f70")
        @Pattern(regexp = "^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[ab89][a-f0-9]{3}-[a-f0-9]{12}$",
                message = "Lock ID must be a valid UUID format"
        )
        String lockId
) {
}
