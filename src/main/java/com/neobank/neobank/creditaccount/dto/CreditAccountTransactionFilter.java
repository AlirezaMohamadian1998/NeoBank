package com.neobank.neobank.creditaccount.dto;

import com.neobank.neobank.transaction.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.PastOrPresent;

import java.time.Instant;

public record CreditAccountTransactionFilter(

        @Schema(description = "Only transactions of this type.")
        TransactionType type,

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
