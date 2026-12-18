package com.neobank.neobank.credithistory.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.loan.LoanStatus;
import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "How one of the customer's Loans has been paid back.")
public record LoanCreditHistoryResponse(
        @Schema(description = "The Loan's 32-character reference.", example = "3f6c1b2a9d8e7f6a5b4c3d2e1f0a9b8c")
        String loanReference,

        CurrencyCode currency,

        @Schema(description = "The amount lent.", example = "20000.00")
        BigDecimal principal,

        @Schema(description = "The number of monthly Installments.", example = "12")
        int termMonths,

        @Schema(description = "The fixed annual interest rate, as a fraction.", example = "0.4499")
        BigDecimal annualInterestRate,

        LoanStatus status,

        @Schema(description = "The day the Loan was paid out.", example = "2026-01-15")
        LocalDate disbursedOn,

        @Schema(description = "The principal still to pay back; 0.00 once paid off.", example = "12450.75")
        BigDecimal outstandingPrincipal,

        @Schema(description = "How many Installments are paid, by Collection, Repayment or Payoff.", example = "5")
        int installmentsPaid,

        @Schema(description = "How many Installments were paid after their due date, or are unpaid past it.", example = "1")
        int lateInstallments,

        @Schema(description = "How many Installments are unpaid past their due date today.", example = "0")
        int overdueInstallments,

        @Schema(description = "Days since the due date of the oldest Installment overdue today; left out when none is.", example = "5")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long daysPastDue,

        @Schema(description = "How many Installments had a Failed Collection.", example = "1")
        int failedCollections,

        @Schema(description = "How many Installments were charged a Late Fee.", example = "0")
        int lateFees,

        @Schema(description = "How many Installments were charged penalty interest.", example = "1")
        int penaltyInterestCharges
) {
}
