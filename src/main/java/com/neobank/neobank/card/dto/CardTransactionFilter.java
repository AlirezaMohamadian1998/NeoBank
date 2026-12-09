package com.neobank.neobank.card.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.PastOrPresent;

import java.time.Instant;

public record CardTransactionFilter(

        @Schema(description = "Only transactions at or after this time; not in the future.", example = "2026-11-01T00:00:00Z")
        @PastOrPresent
        Instant dateFrom,

        @Schema(description = "Only transactions before this time; not in the future.", example = "2026-12-01T00:00:00Z")
        @PastOrPresent
        Instant dateTo
) {
    @AssertTrue(message = "dateFrom must be before or equal to dateTo")
    public boolean isDateRangeValid() {
        return dateFrom == null || dateTo == null || !dateFrom.isAfter(dateTo);
    }
}
