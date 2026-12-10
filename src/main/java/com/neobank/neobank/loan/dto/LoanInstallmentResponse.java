package com.neobank.neobank.loan.dto;

import com.neobank.neobank.loan.LoanInstallmentStatus;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "One Installment of a Loan.")
public record LoanInstallmentResponse(
        @Schema(description = "The Installment's place in the schedule, from 1.", example = "3")
        int installmentNumber,
        @Schema(description = "The day it is due and collected.", example = "2027-01-09")
        LocalDate dueDate,
        @Schema(description = "The principal part.", example = "467.18")
        BigDecimal principalAmount,
        @Schema(description = "The interest part.", example = "102.28")
        BigDecimal interestAmount,
        @Schema(description = "The scheduled amount: principal plus interest.", example = "569.46")
        BigDecimal amount,
        @Schema(description = "The Late Fee: as charged, or what it would be if paid today; zero when none.", example = "0.00")
        BigDecimal lateFee,
        @Schema(description = "Penalty interest for the days past the due date: as charged, or so far if unpaid; zero when none.", example = "0.00")
        BigDecimal penaltyInterest,
        @Schema(description = "Where the Installment is.")
        LoanInstallmentStatus status,
        @Schema(description = "The reference of the Loan Repayment that paid the Installment; null until paid, and for "
                + "Installments settled by a Payoff, which has no Repayment of its own.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String repaymentTransactionReference
) {
}
