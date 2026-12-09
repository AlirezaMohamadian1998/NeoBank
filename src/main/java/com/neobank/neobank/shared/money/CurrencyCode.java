package com.neobank.neobank.shared.money;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = "An ISO 4217 currency code.")
public enum CurrencyCode {
    USD,
    EUR,
    GBP,
    TRY
}
