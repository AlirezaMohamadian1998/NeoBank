package com.neobank.neobank.transaction.deposit.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;

@Schema(description = "Pays money into a Deposit Account.")
public record DepositRequest(

        @Schema(description = "The amount, in `requestedCurrency`, with at most 2 decimals and at most 10,000,000.00.", example = "250.00")
        @Positive(message = "Amount must be a positive number")
        @NotNull(message = "Amount cannot be null")
        @DecimalMax(value = "10000000.00", message = "Amount must not exceed 10,000,000.00")
        @Digits(integer = 17, fraction = 2, message = "Amount must be a valid decimal number")
        BigDecimal amount,

        @Schema(description = "A note shown on the transaction; optional.", example = "Salary")
        @Size(max = 255, message = "Note must not exceed 255 characters")
        String note,

        @Schema(description = "The currency of `amount`. When it differs from the account's currency, `lockId` is required.")
        @NotNull(message = "Currency cannot be null")
        CurrencyCode requestedCurrency,

        @Schema(description = "An FX rate lock id from `POST /api/fx/rate-locks` with `requestedCurrency` as base. Only for a deposit in another currency.", example = "3f2c8a1e-5b7d-4c9e-8f1a-2b3c4d5e6f70")
        @Pattern(regexp = "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$",
                message = "Lock ID must be a valid UUID format"
        )
        String lockId
) {
}
