package com.neobank.neobank.fx.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

@Schema(description = "An FX rate lock.")
public record FxRateLockResponse(
        @Schema(description = "The lock's id, to send as `lockId`.", example = "3f2c8a1e-5b7d-4c9e-8f1a-2b3c4d5e6f70")
        String lockId,

        @Schema(description = "When the lock stops being valid.", example = "2026-12-09T09:35:00Z")
        Instant expiresAt,

        @Schema(description = "The currency the rates convert from.")
        CurrencyCode baseCurrency,

        @Schema(description = "For each currency, how much of it one unit of `baseCurrency` buys; the base itself is 1.", example = "{\"USD\": 1, \"EUR\": 0.92150000, \"GBP\": 0.78930000, \"TRY\": 34.81200000}")
        Map<CurrencyCode, BigDecimal> rates
) {
}
