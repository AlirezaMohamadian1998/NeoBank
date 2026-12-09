package com.neobank.neobank.card.limit.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

@Schema(description = "A card's spending limits.")
public record CardSpendingLimitsResponse(
        @Schema(description = "The most one Purchase may be.", example = "1000.00")
        BigDecimal perTransactionLimit,
        @Schema(description = "The most the card may spend in one day (UTC).", example = "2500.00")
        BigDecimal dailyLimit,
        @Schema(description = "What the card has spent today (UTC): every Purchase authorized today, even if later released or refunded.", example = "120.50")
        BigDecimal spentToday,
        @Schema(description = "The currency of the limits: the funding account's currency.")
        CurrencyCode currency
) {
}
