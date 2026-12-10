package com.neobank.neobank.loan.dto;

import com.neobank.neobank.loan.LoanStatus;
import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "A Loan.")
public record LoanResponse(
        @Schema(description = "The Loan's reference.", example = "8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b")
        String loanReference,
        @Schema(description = "Whether the Loan is still being paid back.")
        LoanStatus status,
        @Schema(description = "The Loan's currency: that of its accounts.")
        CurrencyCode currency,
        @Schema(description = "The amount lent.", example = "12000.00")
        BigDecimal principal,
        @Schema(description = "The fixed yearly interest rate, as a fraction: 0.1299 is 12.99%.", example = "0.1299")
        BigDecimal annualInterestRate,
        @Schema(description = "The number of monthly Installments.", example = "24")
        int termMonths,
        @Schema(description = "The regular Installment amount; the last one may differ by the rounding.", example = "569.46")
        BigDecimal installmentAmount,
        @Schema(description = "The principal not yet paid back.", example = "9450.12")
        BigDecimal outstandingPrincipal,
        @Schema(description = "The due date of the earliest unpaid Installment; null when paid off.", example = "2027-01-09")
        LocalDate nextDueDate,
        @Schema(description = "The amount of the earliest unpaid Installment, without Late Fee or penalty interest; null when paid off.", example = "569.46")
        BigDecimal nextInstallmentAmount,
        @Schema(description = "Whether any Installment is overdue.", example = "false")
        boolean overdue,
        @Schema(description = "What a `DUE_AND_OVERDUE` Repayment would take today: every Installment due today or overdue, with its "
                + "Late Fee and penalty interest. Penalty interest grows each day, so this can rise tomorrow. Zero when nothing is due.", example = "0.00")
        BigDecimal dueAndOverdueAmount,
        @Schema(description = "What a `DUE_OVERDUE_AND_CURRENT` Repayment would take today: `dueAndOverdueAmount` plus the next "
                + "Installment not yet due. Zero when paid off.", example = "569.46")
        BigDecimal dueOverdueAndCurrentAmount,
        @Schema(description = "The 14-digit number of the Current Account the Loan was paid into.", example = "40281937465012")
        String disbursementAccountNumber,
        @Schema(description = "The 14-digit number of the Current Account Installments are collected from.", example = "40281937465012")
        String repaymentAccountNumber
) {
}
