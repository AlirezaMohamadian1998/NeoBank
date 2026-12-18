package com.neobank.neobank.card.credit.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "A Credit Card Application.")
public record CreditCardApplicationRequest(
        @Schema(description = "The credit account's currency; it can't change later.")
        @NotNull(message = "Currency cannot be null")
        CurrencyCode currency
) {
}
