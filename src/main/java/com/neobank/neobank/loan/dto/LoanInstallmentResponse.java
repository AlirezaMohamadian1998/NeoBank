package com.neobank.neobank.loan.dto;

import com.neobank.neobank.loan.LoanInstallmentStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

public record LoanInstallmentResponse(
        int installmentNumber,
        LocalDate dueDate,
        BigDecimal principalAmount,
        BigDecimal interestAmount,
        BigDecimal amount,
        BigDecimal lateFee,
        BigDecimal penaltyInterest,
        LoanInstallmentStatus status
) {
}
