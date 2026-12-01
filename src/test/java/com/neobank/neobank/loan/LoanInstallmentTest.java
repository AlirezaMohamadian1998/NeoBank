package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoanInstallmentTest {

    private final LoanInstallment firstInstallment = loanDisbursedOn(LocalDate.of(2026, 1, 15))
            .getInstallments()
            .getFirst();

    @ParameterizedTest
    @CsvSource({
            "2026-02-14, SCHEDULED",
            "2026-02-15, DUE",
            "2026-02-16, OVERDUE"
    })
    void unpaidInstallmentStatusFollowsItsDueDate(LocalDate today, LoanInstallmentStatus expectedStatus) {
        assertThat(firstInstallment.getDueDate()).isEqualTo(LocalDate.of(2026, 2, 15));
        assertThat(firstInstallment.getStatus(today)).isEqualTo(expectedStatus);
    }

    @Test
    void paidInstallmentIsPaidWhateverTheDate() {
        payFirstInstallment();

        assertThat(firstInstallment.getStatus(LocalDate.of(2026, 2, 1))).isEqualTo(LoanInstallmentStatus.PAID);
        assertThat(firstInstallment.getStatus(LocalDate.of(2026, 2, 15))).isEqualTo(LoanInstallmentStatus.PAID);
        assertThat(firstInstallment.getStatus(LocalDate.of(2026, 3, 1))).isEqualTo(LoanInstallmentStatus.PAID);
    }

    @Test
    void installmentCannotBePaidTwice() {
        payFirstInstallment();

        assertThatThrownBy(() -> firstInstallment.recordPayment(
                transaction(TransactionType.LOAN_INTEREST, firstInstallment.getInterestAmount(), "f".repeat(32)),
                null,
                null,
                transaction(TransactionType.LOAN_REPAYMENT, firstInstallment.getAmount(), "0".repeat(32))
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Installment is already paid");
    }

    @Test
    void paymentNeedsTheRightTransactionTypes() {
        BankTransaction interest = transaction(TransactionType.LOAN_INTEREST, firstInstallment.getInterestAmount(), "d".repeat(32));
        BankTransaction repayment = transaction(TransactionType.LOAN_REPAYMENT, firstInstallment.getAmount(), "e".repeat(32));
        BankTransaction deposit = transaction(TransactionType.DEPOSIT, new BigDecimal("25.00"), "f".repeat(32));

        assertThatThrownBy(() -> firstInstallment.recordPayment(interest, null, null, deposit))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Repayment transaction must be of type LOAN_REPAYMENT");
        assertThatThrownBy(() -> firstInstallment.recordPayment(deposit, null, null, repayment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Interest transaction must be of type LOAN_INTEREST");
        assertThatThrownBy(() -> firstInstallment.recordPayment(null, null, null, repayment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("An interest transaction is required exactly when the installment has interest");
        assertThatThrownBy(() -> firstInstallment.recordPayment(interest, deposit, null, repayment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Late fee transaction must be of type LOAN_LATE_FEE");
        assertThatThrownBy(() -> firstInstallment.recordPayment(interest, null, deposit, repayment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Penalty interest transaction must be of type LOAN_PENALTY_INTEREST");
        assertThat(firstInstallment.getRepaymentTransaction()).isNull();
    }

    @Test
    void amountIsPrincipalPlusInterest() {
        assertThat(firstInstallment.getAmount())
                .isEqualTo(firstInstallment.getPrincipalAmount().add(firstInstallment.getInterestAmount()));
    }

    @ParameterizedTest
    @CsvSource({
            "2026-02-15, 0.00",
            "2026-02-20, 0.00",
            "2026-02-21, 25.00",
            "2026-06-01, 25.00"
    })
    void lateFeeIsOwedOnlyAfterTheGracePeriod(LocalDate today, String expectedFee) {
        assertThat(firstInstallment.getLateFee(today, loanProperties("25.00"))).isEqualByComparingTo(expectedFee);
    }

    @Test
    void lateFeeIsCappedAtTheInstallmentAmount() {
        assertThat(firstInstallment.getAmount()).isEqualByComparingTo("888.49");
        assertThat(firstInstallment.getLateFee(LocalDate.of(2026, 3, 1), loanProperties("1000.00")))
                .isEqualByComparingTo("888.49");
    }

    @Test
    void installmentPaidWithinTheGracePeriodOwesNoLateFeeLater() {
        payFirstInstallment();

        assertThat(firstInstallment.getLateFee(LocalDate.of(2026, 6, 1), loanProperties("25.00"))).isEqualByComparingTo("0.00");
    }

    @Test
    void lateFeePaidWithTheInstallmentIsTheCollectedAmountEvenIfTheConfigChanges() {
        firstInstallment.recordPayment(
                transaction(TransactionType.LOAN_INTEREST, firstInstallment.getInterestAmount(), "a".repeat(32)),
                transaction(TransactionType.LOAN_LATE_FEE, new BigDecimal("25.00"), "c".repeat(32)),
                null,
                transaction(TransactionType.LOAN_REPAYMENT, firstInstallment.getAmount(), "b".repeat(32))
        );

        assertThat(firstInstallment.getLateFeeTransaction()).isNotNull();
        assertThat(firstInstallment.getLateFee(LocalDate.of(2026, 6, 1), loanProperties("40.00"))).isEqualByComparingTo("25.00");
    }

    @Test
    void interestAndPenaltiesCanBeRecordedWithoutARepayment() {
        firstInstallment.recordInterestAndPenalties(
                transaction(TransactionType.LOAN_INTEREST, firstInstallment.getInterestAmount(), "a".repeat(32)),
                transaction(TransactionType.LOAN_LATE_FEE, new BigDecimal("25.00"), "c".repeat(32)),
                transaction(TransactionType.LOAN_PENALTY_INTEREST, new BigDecimal("12.41"), "d".repeat(32))
        );

        assertThat(firstInstallment.getRepaymentTransaction()).isNull();
        assertThat(firstInstallment.getLateFee(LocalDate.of(2026, 6, 1), loanProperties("40.00"))).isEqualByComparingTo("25.00");
        assertThat(firstInstallment.getPenaltyInterest(LocalDate.of(2026, 6, 1), loanProperties("25.00"))).isEqualByComparingTo("12.41");
    }

    @Test
    void lateFeeCannotExceedTheInstallmentAmount() {
        assertThatThrownBy(() -> firstInstallment.recordPayment(
                transaction(TransactionType.LOAN_INTEREST, firstInstallment.getInterestAmount(), "a".repeat(32)),
                transaction(TransactionType.LOAN_LATE_FEE, new BigDecimal("888.50"), "c".repeat(32)),
                null,
                transaction(TransactionType.LOAN_REPAYMENT, firstInstallment.getAmount(), "b".repeat(32))
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Late fee must not exceed the installment amount");
        assertThat(firstInstallment.getRepaymentTransaction()).isNull();
    }

    @ParameterizedTest
    @CsvSource({
            "2026-02-10, 0.00",
            "2026-02-15, 0.00",
            "2026-02-16, 0.41",
            "2026-03-17, 12.41"
    })
    void penaltyInterestGrowsWithEachDayOverdue(LocalDate today, String expectedPenalty) {
        // 888.49 × (0.12 + 0.05) ÷ 365 per day
        assertThat(firstInstallment.getPenaltyInterest(today, loanProperties("25.00"))).isEqualByComparingTo(expectedPenalty);
    }

    @Test
    void paidInstallmentOwesNoPenaltyInterest() {
        payFirstInstallment();

        assertThat(firstInstallment.getPenaltyInterest(LocalDate.of(2026, 6, 1), loanProperties("25.00"))).isEqualByComparingTo("0.00");
    }

    @Test
    void penaltyInterestPaidWithTheInstallmentIsTheCollectedAmount() {
        firstInstallment.recordPayment(
                transaction(TransactionType.LOAN_INTEREST, firstInstallment.getInterestAmount(), "a".repeat(32)),
                null,
                transaction(TransactionType.LOAN_PENALTY_INTEREST, new BigDecimal("12.41"), "c".repeat(32)),
                transaction(TransactionType.LOAN_REPAYMENT, firstInstallment.getAmount(), "b".repeat(32))
        );

        assertThat(firstInstallment.getPenaltyInterestTransaction()).isNotNull();
        assertThat(firstInstallment.getPenaltyInterest(LocalDate.of(2026, 6, 1), loanProperties("25.00"))).isEqualByComparingTo("12.41");
    }

    @Test
    void statusNeedsToday() {
        assertThatThrownBy(() -> firstInstallment.getStatus(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Today must not be null");
    }

    private void payFirstInstallment() {
        firstInstallment.recordPayment(
                transaction(TransactionType.LOAN_INTEREST, firstInstallment.getInterestAmount(), "a".repeat(32)),
                null,
                null,
                transaction(TransactionType.LOAN_REPAYMENT, firstInstallment.getAmount(), "b".repeat(32))
        );
    }

    private static BankTransaction transaction(TransactionType type, BigDecimal amount, String reference) {
        return BankTransaction.createNew(amount, CurrencyCode.USD, type, reference, null);
    }

    private static Loan loanDisbursedOn(LocalDate disbursedOn) {
        Customer customer = TestFixtures.customer("customer@example.com");
        Account account = TestFixtures.currentAccount("12345678900987", "c".repeat(32), customer, CurrencyCode.USD);

        return Loan.createNew(
                "a".repeat(32),
                "b".repeat(32),
                customer,
                account,
                account,
                new BigDecimal("10000.00"),
                new BigDecimal("0.12"),
                12,
                disbursedOn
        );
    }

    private static LoanProperties loanProperties(String lateFee) {
        return new LoanProperties(6, 60, 2, 5, new BigDecimal("0.05"), Map.of(
                CurrencyCode.USD,
                new LoanProperties.CurrencyLoanTerms(
                        new BigDecimal("500.00"),
                        new BigDecimal("50000.00"),
                        new BigDecimal(lateFee),
                        List.of(new LoanProperties.RateBand(60, new BigDecimal("0.12")))
                )
        ));
    }
}
