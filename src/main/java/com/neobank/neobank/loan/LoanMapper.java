package com.neobank.neobank.loan;

import com.neobank.neobank.loan.dto.LoanCurrencyTermsResponse;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.loan.dto.LoanPreviewResponse;
import com.neobank.neobank.loan.dto.LoanRateBandResponse;
import com.neobank.neobank.loan.dto.LoanResponse;
import com.neobank.neobank.loan.dto.LoanSummaryResponse;
import com.neobank.neobank.loan.dto.LoanTermsResponse;
import com.neobank.neobank.shared.money.CurrencyCode;
import lombok.experimental.UtilityClass;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@UtilityClass
public class LoanMapper {

    public static LoanTermsResponse toTermsResponse(LoanProperties properties) {
        return new LoanTermsResponse(
                properties.minTermMonths(),
                properties.maxTermMonths(),
                properties.lateFeeGraceDays(),
                properties.penaltyInterestMargin(),
                Arrays.stream(CurrencyCode.values())
                        .map(currency -> {
                            LoanProperties.CurrencyLoanTerms terms = properties.currencies().get(currency);

                            return new LoanCurrencyTermsResponse(
                                    currency,
                                    terms.minPrincipal(),
                                    terms.maxPrincipal(),
                                    terms.lateFee(),
                                    terms.rateBands().stream()
                                            .map(band -> new LoanRateBandResponse(band.maxTermMonths(), band.annualInterestRate()))
                                            .toList()
                            );
                        })
                        .toList()
        );
    }

    public static LoanPreviewResponse toPreviewResponse(
            CurrencyCode currency,
            BigDecimal principal,
            BigDecimal annualInterestRate,
            List<Loan.ScheduledInstallment> schedule
    ) {
        BigDecimal totalInterest = schedule.stream()
                .map(Loan.ScheduledInstallment::interestAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new LoanPreviewResponse(
                currency,
                principal,
                schedule.size(),
                annualInterestRate,
                schedule.getFirst().amount(),
                schedule.getLast().amount(),
                totalInterest,
                principal.add(totalInterest)
        );
    }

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

    public static LoanResponse toResponse(Loan loan, LocalDate today, LoanProperties loanProperties) {
        Optional<LoanInstallment> nextUnpaidInstallment = loan.getNextUnpaidInstallment();

        // the same installments a repayment with each scope pays
        BigDecimal dueAndOverdueAmount = loan.getUnpaidInstallmentsDueBy(today).stream()
                .map(installment -> installment.getAmountToCollect(today, loanProperties))
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        BigDecimal dueOverdueAndCurrentAmount = dueAndOverdueAmount.add(loan.getCurrentInstallmentIfUnpaid(today)
                .map(installment -> installment.getAmountToCollect(today, loanProperties))
                .orElse(BigDecimal.ZERO));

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
                dueAndOverdueAmount,
                dueOverdueAndCurrentAmount,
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
                installment.getStatus(today),
                installment.getRepaymentTransaction() == null ? null : installment.getRepaymentTransaction().getReference(),
                installment.getPaidOn(),
                installment.getDaysLate(today)
        );
    }
}
