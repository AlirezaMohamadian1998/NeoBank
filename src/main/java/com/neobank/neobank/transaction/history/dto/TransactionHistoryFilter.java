package com.neobank.neobank.transaction.history.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.Instant;

public record TransactionHistoryFilter(

        @Schema(description = "Only lines on this Deposit Account of the customer's.", example = "40281937465012")
        @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
        String accountNumber,

        @Schema(description = "Only transactions of this type.")
        TransactionType type,

        @Schema(description = "Only money coming in (`CREDIT`) or going out (`DEBIT`).")
        EntryDirection direction,

        @Schema(description = "Only transactions made in this currency.")
        CurrencyCode requestedCurrency,

        @Schema(description = "Only transactions at or after this time; not in the future.", example = "2026-11-01T00:00:00Z")
        @PastOrPresent
        Instant dateFrom,

        @Schema(description = "Only transactions before this time; not in the future.", example = "2026-12-01T00:00:00Z")
        @PastOrPresent
        Instant dateTo,

        @Schema(description = "Only lines whose `appliedAmount` is at least this.", example = "10.00")
        @Positive
        BigDecimal appliedMin,

        @Schema(description = "Only lines whose `appliedAmount` is at most this.", example = "500.00")
        @Positive
        BigDecimal appliedMax
) {
    @AssertTrue(message = "Maximum amount must be greater than or equal to minimum amount")
    public boolean isAmountRangeValid() {
        return appliedMin == null || appliedMax == null || appliedMin.compareTo(appliedMax) <= 0;
    }

    @AssertTrue(message = "dateFrom must be before or equal to dateTo")
    public boolean isDateRangeValid() {
        return dateFrom == null || dateTo == null || !dateFrom.isAfter(dateTo);
    }
}
