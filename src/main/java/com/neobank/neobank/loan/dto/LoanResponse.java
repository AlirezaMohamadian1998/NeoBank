package com.neobank.neobank.loan.dto;

import com.neobank.neobank.loan.LoanStatus;
import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record LoanResponse(
        String loanReference,
        LoanStatus status,
        CurrencyCode currency,
        BigDecimal principal,
        BigDecimal annualInterestRate,
        int termMonths,
        BigDecimal installmentAmount,
        BigDecimal outstandingPrincipal,
        LocalDate nextDueDate,
        BigDecimal nextInstallmentAmount,
        boolean overdue,
        String disbursementAccountNumber,
        String repaymentAccountNumber,
        List<LoanInstallmentResponse> installments
) {
}
