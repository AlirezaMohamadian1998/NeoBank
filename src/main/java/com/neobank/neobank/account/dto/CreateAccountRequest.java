package com.neobank.neobank.account.dto;

import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = "Opens a Deposit Account.")
public record CreateAccountRequest(
        @Schema(description = "A name the customer gives the account; optional.", example = "Holiday savings")
        @Size(max = 80, message = "Name must not exceed 80 characters")
        String name,

        @Schema(description = "The kind of account to open.")
        @NotNull(message = "Account type cannot be null")
        AccountType accountType,

        @Schema(description = "The account's currency; it can't change later.")
        @NotNull(message = "Currency cannot be null")
        CurrencyCode currency
) {
}
