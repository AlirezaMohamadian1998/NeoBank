package com.neobank.neobank.transaction.transfer.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;

@Schema(description = "Moves money to another Deposit Account.")
public record TransferRequest(

        @Schema(description = "The amount, in `currency`, with at most 2 decimals.", example = "75.50")
        @Positive(message = "Amount must be a positive number")
        @NotNull(message = "Amount cannot be null")
        @Digits(integer = 17, fraction = 2, message = "Amount must be a valid decimal number")
        BigDecimal amount,

        @Schema(description = "The 14-digit number of the account to pay into, the customer's own or someone else's.", example = "40281937465099")
        @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
        @NotBlank(message = "Destination account number cannot be blank")
        String destinationAccountNumber,

        @Schema(description = "A note shown on the transaction; optional.", example = "Rent")
        @Size(max = 255, message = "Note must not exceed 255 characters")
        String note,

        @Schema(description = "The currency of `amount`; it can differ from both accounts' currencies.")
        @NotNull(message = "Currency cannot be null")
        CurrencyCode currency,

        @Schema(description = "An FX rate lock id from `POST /api/fx/rate-locks` with `currency` as base. Only when a conversion is needed.", example = "3f2c8a1e-5b7d-4c9e-8f1a-2b3c4d5e6f70")
        @Pattern(regexp = "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$",
                message = "Lock ID must be a valid UUID format"
        )
        String lockId
) {
}
