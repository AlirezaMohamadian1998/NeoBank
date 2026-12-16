package com.neobank.neobank.admin.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionStatus;
import com.neobank.neobank.transaction.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;

public record BankTransactionFilter(
        @Schema(description = "Only transactions of this type.")
        TransactionType type,

        @Schema(description = "Only transactions in this status.")
        TransactionStatus status,

        @Schema(description = "Only transactions made in this currency.")
        CurrencyCode requestedCurrency,

        @Schema(description = "Only transactions at or after this time; not in the future.", example = "2026-11-01T00:00:00Z")
        @PastOrPresent
        Instant dateFrom,

        @Schema(description = "Only transactions before this time; not in the future.", example = "2026-12-01T00:00:00Z")
        @PastOrPresent
        Instant dateTo,

        @Schema(description = "Only transactions that touch an account or credit card of this customer.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
        @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters")
        String customerReference
) {
    @AssertTrue(message = "dateFrom must be before or equal to dateTo")
    public boolean isDateRangeValid() {
        return dateFrom == null || dateTo == null || !dateFrom.isAfter(dateTo);
    }
}
