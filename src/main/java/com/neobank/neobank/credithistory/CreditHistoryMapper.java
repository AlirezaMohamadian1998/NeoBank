package com.neobank.neobank.credithistory;

import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.StatementPaymentOutcome;
import com.neobank.neobank.credithistory.dto.CreditAccountCreditHistoryResponse;
import com.neobank.neobank.credithistory.dto.LoanCreditHistoryResponse;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanInstallmentStatus;
import lombok.experimental.UtilityClass;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

@UtilityClass
public class CreditHistoryMapper {
    public static LoanCreditHistoryResponse toLoanHistory(Loan loan, LocalDate today) {
        List<LoanInstallment> installments = loan.getInstallments();
        List<LoanInstallment> overdue = installments.stream()
                .filter(installment -> installment.getStatus(today) == LoanInstallmentStatus.OVERDUE)
                .toList();

        return new LoanCreditHistoryResponse(
                loan.getLoanReference(),
                loan.getCurrency(),
                loan.getPrincipal(),
                loan.getTermMonths(),
                loan.getAnnualInterestRate(),
                loan.getStatus(),
                LocalDate.ofInstant(loan.getCreatedAt(), ZoneOffset.UTC),
                loan.getOutstandingPrincipal(),
                count(installments, LoanInstallment::isPaid),
                count(installments, installment -> installment.getDaysLate(today) > 0),
                overdue.size(),
                overdue.stream().map(installment -> installment.getDaysLate(today)).max(Long::compare).orElse(null),
                count(installments, installment -> installment.getFailedCollectionAt() != null),
                count(installments, installment -> installment.getLateFeeTransaction() != null),
                count(installments, installment -> installment.getPenaltyInterestTransaction() != null)
        );
    }

    public static CreditAccountCreditHistoryResponse toCreditAccountHistory(CreditAccount creditAccount, List<StatementPaymentOutcome> outcomes) {
        return new CreditAccountCreditHistoryResponse(
                creditAccount.getAccountNumber(),
                creditAccount.getCurrency(),
                creditAccount.getCreditLimit(),
                creditAccount.getLedgerAccount().getBalance().max(new BigDecimal("0.00")),
                creditAccount.getAvailableCredit(),
                creditAccount.getLedgerAccount().getStatus(),
                LocalDate.ofInstant(creditAccount.getCreatedAt(), ZoneOffset.UTC),
                outcomes.size(),
                Collections.frequency(outcomes, StatementPaymentOutcome.PAID_IN_FULL),
                Collections.frequency(outcomes, StatementPaymentOutcome.PARTIALLY_PAID),
                Collections.frequency(outcomes, StatementPaymentOutcome.MISSED),
                Collections.frequency(outcomes, StatementPaymentOutcome.OPEN)
        );
    }

    private static int count(List<LoanInstallment> installments, Predicate<LoanInstallment> condition) {
        return (int) installments.stream().filter(condition).count();
    }
}
