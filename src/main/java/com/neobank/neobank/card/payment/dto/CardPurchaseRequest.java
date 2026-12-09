package com.neobank.neobank.card.payment.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;

@Schema(description = "A card payment to a merchant.")
public record CardPurchaseRequest(
        @Schema(description = "The 14-digit number of the merchant's Deposit Account at the bank. Leave out for an outside merchant, whose payment is captured at once.", example = "40281937465099")
        @Nullable
        @Pattern(regexp = "\\d{14}", message = "Account number must be 14 digits")
        String merchantAccountNumber,

        @Schema(description = "The currency of `amount`; it can differ from the card's.")
        @NotNull(message = "Currency cannot be null")
        CurrencyCode currency,

        @Schema(description = "The amount the merchant asks for, in `currency`, with at most 2 decimals.", example = "49.90")
        @Positive(message = "Amount must be a positive number")
        @NotNull(message = "Amount cannot be null")
        @Digits(integer = 17, fraction = 2, message = "Amount must be a valid decimal number")
        BigDecimal amount,

        @Schema(description = "A note shown on the transaction; optional, not blank.", example = "Lunch")
        @Pattern(regexp = "(?s).*\\S.*", message = "Note must not be blank")
        @Size(max = 255, message = "Note must not exceed 255 characters")
        String note,

        @Schema(description = "The merchant's name, shown on the transaction.", example = "Corner Coffee")
        @Size(max = 128, message = "Merchant name must not exceed 128 characters")
        @NotBlank(message = "Merchant name must not be null or blank")
        String merchantName
) {
}
