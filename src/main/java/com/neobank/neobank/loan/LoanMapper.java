package com.neobank.neobank.loan;

import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.loan.dto.LoanResponse;
import com.neobank.neobank.loan.dto.LoanSummaryResponse;
import lombok.experimental.UtilityClass;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

@UtilityClass
public class LoanMapper {

    public static LoanSummaryResponse toSummaryResponse(Loan loan, LocalDate today) {
        Optional<LoanInstallment> nextUnpaidInstallment = loan.getNextUnpaidInstallment();

        return new LoanSummaryResponse(
                loan.getLoanReference(),
                loan.getStatus(),
                loan.getCurrency(),
                loan.getPrincipal(),
                loan.getAnnualInterestRate(),
                loan.getTermMonths(),
                loan.getInstallmentAmount(),
                loan.getOutstandingPrincipal(),
                nextUnpaidInstallment.map(LoanInstallment::getDueDate).orElse(null),
                nextUnpaidInstallment.map(LoanInstallment::getAmount).orElse(null),
                loan.hasOverdueInstallment(today)
        );
    }

    public static LoanResponse toResponse(Loan loan, LocalDate today) {
        Optional<LoanInstallment> nextUnpaidInstallment = loan.getNextUnpaidInstallment();

        return new LoanResponse(
                loan.getLoanReference(),
                loan.getStatus(),
                loan.getCurrency(),
                loan.getPrincipal(),
                loan.getAnnualInterestRate(),
                loan.getTermMonths(),
                loan.getInstallmentAmount(),
                loan.getOutstandingPrincipal(),
                nextUnpaidInstallment.map(LoanInstallment::getDueDate).orElse(null),
                nextUnpaidInstallment.map(LoanInstallment::getAmount).orElse(null),
                loan.hasOverdueInstallment(today),
                loan.getDisbursementAccount().getAccountNumber(),
                loan.getRepaymentAccount().getAccountNumber()
        );
    }

    public static LoanInstallmentResponse toInstallmentResponse(
            LoanInstallment installment,
            LocalDate today,
            BigDecimal lateFee,
            BigDecimal penaltyInterest
    ) {
        return new LoanInstallmentResponse(
                installment.getInstallmentNumber(),
                installment.getDueDate(),
                installment.getPrincipalAmount(),
                installment.getInterestAmount(),
                installment.getAmount(),
                lateFee,
                penaltyInterest,
                installment.getStatus(today)
        );
    }
}
