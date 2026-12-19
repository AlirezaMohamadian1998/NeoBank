package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class LoanTest {

    private static final String LOAN_REFERENCE = "a".repeat(32);

    private static final String LEDGER_REFERENCE = "b".repeat(32);

    private final Customer customer = TestFixtures.customer("customer@example.com");

    private final Account account = TestFixtures.currentAccount("12345678900987", "c".repeat(32), customer, CurrencyCode.USD);

    @Test
    void createNewPreservesValuesAndCreatesAnActiveAssetLedger() {
        Loan loan = loan(new BigDecimal("10000"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThat(loan.getLoanReference()).isEqualTo(LOAN_REFERENCE);
        assertThat(loan.getCustomer()).isSameAs(customer);
        assertThat(loan.getDisbursementAccount()).isSameAs(account);
        assertThat(loan.getRepaymentAccount()).isSameAs(account);
        assertThat(loan.getPrincipal()).isEqualTo(new BigDecimal("10000.00"));
        assertThat(loan.getAnnualInterestRate()).isEqualTo(new BigDecimal("0.1200"));
        assertThat(loan.getTermMonths()).isEqualTo(12);
        assertThat(loan.getCurrency()).isEqualTo(CurrencyCode.USD);
        assertThat(loan.getDisbursementTransaction()).isNull();

        LedgerAccount ledgerAccount = loan.getLedgerAccount();
        assertThat(ledgerAccount.getLedgerReference()).isEqualTo(LEDGER_REFERENCE);
        assertThat(ledgerAccount.getType()).isEqualTo(LedgerAccountType.ASSET);
        assertThat(ledgerAccount.getMinBalance()).isEqualByComparingTo("0.00");
        assertThat(ledgerAccount.getMaxBalance()).isNull();
        assertThat(ledgerAccount.getStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
        assertThat(ledgerAccount.getBalance()).isEqualByComparingTo("0.00");
    }

    @Test
    void scheduleHasEqualInstallmentsWithTheInterestOfTheRemainingPrincipal() {
        List<LoanInstallment> installments =
                loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15)).getInstallments();

        assertThat(installments).hasSize(12);
        assertThat(installments).extracting(LoanInstallment::getInstallmentNumber)
                .containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);

        assertThat(installments.getFirst().getInterestAmount()).isEqualTo(new BigDecimal("100.00"));
        assertThat(installments.getFirst().getPrincipalAmount()).isEqualTo(new BigDecimal("788.49"));
        assertThat(installments.get(1).getInterestAmount()).isEqualTo(new BigDecimal("92.12"));
        assertThat(installments.get(1).getPrincipalAmount()).isEqualTo(new BigDecimal("796.37"));

        assertThat(installments.subList(0, 11))
                .extracting(LoanInstallment::getAmount)
                .containsOnly(new BigDecimal("888.49"));
    }

    @Test
    void lastInstallmentTakesTheRoundingRemainderSoThePrincipalIsRepaidExactly() {
        List<LoanInstallment> installments =
                loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15)).getInstallments();

        BigDecimal repaidPrincipal = installments.stream()
                .map(LoanInstallment::getPrincipalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        assertThat(repaidPrincipal).isEqualTo(new BigDecimal("10000.00"));
        assertThat(installments.getLast().getAmount())
                .isCloseTo(new BigDecimal("888.49"), within(new BigDecimal("0.10")));
    }

    @ParameterizedTest
    @CsvSource({
            "2026-01-15, 2026-02-15, 2026-03-15, 2027-01-15",
            "2026-01-28, 2026-02-28, 2026-03-28, 2027-01-28",
            "2026-01-31, 2026-02-28, 2026-03-28, 2027-01-28"
    })
    void installmentsAreDueMonthlyOnTheDisbursementDayCappedAtThe28th(
            LocalDate disbursedOn,
            LocalDate firstDueDate,
            LocalDate secondDueDate,
            LocalDate lastDueDate
    ) {
        List<LoanInstallment> installments =
                loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, disbursedOn).getInstallments();

        assertThat(installments.getFirst().getDueDate()).isEqualTo(firstDueDate);
        assertThat(installments.get(1).getDueDate()).isEqualTo(secondDueDate);
        assertThat(installments.getLast().getDueDate()).isEqualTo(lastDueDate);
    }

    @Test
    void oneMonthLoanIsRepaidInOneInstallmentWithOneMonthOfInterest() {
        List<LoanInstallment> installments =
                loan(new BigDecimal("1200.00"), new BigDecimal("0.12"), 1, LocalDate.of(2026, 1, 15)).getInstallments();

        assertThat(installments).hasSize(1);
        assertThat(installments.getFirst().getPrincipalAmount()).isEqualTo(new BigDecimal("1200.00"));
        assertThat(installments.getFirst().getInterestAmount()).isEqualTo(new BigDecimal("12.00"));
    }

    @Test
    void newLoanIsActiveAndPaidOffOnceItsLedgerIsClosed() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.ACTIVE);

        loan.getLedgerAccount().close(Instant.parse("2026-06-15T14:30:00Z"));

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.PAID_OFF);
    }

    @Test
    void outstandingPrincipalIsTheLedgerBalance() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        loan.getLedgerAccount().debit(new BigDecimal("10000.00"));

        assertThat(loan.getOutstandingPrincipal()).isEqualByComparingTo("10000.00");
    }

    @Test
    void installmentAmountIsTheScheduledMonthlyAmount() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThat(loan.getInstallmentAmount()).isEqualTo(new BigDecimal("888.49"));
    }

    @Test
    void nextUnpaidInstallmentOfANewLoanIsTheFirst() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThat(loan.getNextUnpaidInstallment()).containsSame(loan.getInstallments().getFirst());
    }

    @Test
    void unpaidInstallmentsDueByTodayAreTheDueAndOverdueOnesInOrder() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThat(loan.getUnpaidInstallmentsDueBy(LocalDate.of(2026, 2, 14))).isEmpty();
        assertThat(loan.getUnpaidInstallmentsDueBy(LocalDate.of(2026, 3, 15)))
                .extracting(LoanInstallment::getInstallmentNumber)
                .containsExactly(1, 2);
    }

    @Test
    void paidInstallmentsAreNotDueAnymore() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));
        pay(loan.getInstallments().getFirst());

        assertThat(loan.getUnpaidInstallmentsDueBy(LocalDate.of(2026, 3, 15)))
                .extracting(LoanInstallment::getInstallmentNumber)
                .containsExactly(2);
    }

    @Test
    void currentInstallmentIsTheFirstOneDueAfterToday() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThat(loan.getCurrentInstallmentIfUnpaid(LocalDate.of(2026, 2, 15)))
                .containsSame(loan.getInstallments().get(1));
    }

    @Test
    void prepaidCurrentInstallmentLeavesNothingToPayAhead() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));
        pay(loan.getInstallments().getFirst());

        assertThat(loan.getCurrentInstallmentIfUnpaid(LocalDate.of(2026, 2, 1))).isEmpty();
    }

    @Test
    void loanPastItsLastDueDateHasNoCurrentInstallment() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThat(loan.getCurrentInstallmentIfUnpaid(LocalDate.of(2027, 1, 15))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "2026-01-20, 2026-02-15",
            "2026-02-15, 2026-02-15",
            "2026-02-16, 2026-03-15",
            "2027-02-01, 2027-02-01"
    })
    void nextScheduledDueDateIsTheFirstOnOrAfterTodayOrTodayOnceTheScheduleHasEnded(LocalDate today, LocalDate expected) {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThat(loan.getNextScheduledDueDate(today)).isEqualTo(expected);
    }

    @Test
    void unpaidInstallmentsDueByTheNextScheduledDueDateIncludeTheOverdueOnes() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThat(loan.getUnpaidInstallmentsDueBy(loan.getNextScheduledDueDate(LocalDate.of(2026, 1, 20))))
                .extracting(LoanInstallment::getInstallmentNumber)
                .containsExactly(1);
        assertThat(loan.getUnpaidInstallmentsDueBy(loan.getNextScheduledDueDate(LocalDate.of(2026, 3, 20))))
                .extracting(LoanInstallment::getInstallmentNumber)
                .containsExactly(1, 2, 3);
    }

    @Test
    void nextScheduledDueDateOnADueDateDoesNotReachIntoTheNextPeriod() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThat(loan.getUnpaidInstallmentsDueBy(loan.getNextScheduledDueDate(LocalDate.of(2026, 2, 15))))
                .extracting(LoanInstallment::getInstallmentNumber)
                .containsExactly(1);
    }

    @Test
    void prepaidInstallmentIsNotDueByTheNextScheduledDueDate() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));
        pay(loan.getInstallments().getFirst());

        assertThat(loan.getUnpaidInstallmentsDueBy(loan.getNextScheduledDueDate(LocalDate.of(2026, 2, 1)))).isEmpty();
    }

    @Test
    void pastTheLastDueDateEveryUnpaidInstallmentIsDueByTheNextScheduledDueDate() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThat(loan.getUnpaidInstallmentsDueBy(loan.getNextScheduledDueDate(LocalDate.of(2027, 2, 1)))).hasSize(12);
    }

    @ParameterizedTest
    @CsvSource({
            "2026-02-15, false",
            "2026-02-16, true"
    })
    void loanIsOverdueOnceAnUnpaidInstallmentIsPastItsDueDate(LocalDate today, boolean expectedOverdue) {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThat(loan.hasOverdueInstallment(today)).isEqualTo(expectedOverdue);
    }

    @Test
    void disbursementIsRecordedOnce() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));
        BankTransaction disbursement = transaction(TransactionType.LOAN_DISBURSEMENT, "d".repeat(32));

        loan.recordDisbursement(disbursement);

        assertThat(loan.getDisbursementTransaction()).isSameAs(disbursement);
        assertThatThrownBy(() -> loan.recordDisbursement(transaction(TransactionType.LOAN_DISBURSEMENT, "e".repeat(32))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Loan is already disbursed");
    }

    @Test
    void disbursementOfAnotherTransactionTypeIsRejected() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThatThrownBy(() -> loan.recordDisbursement(transaction(TransactionType.DEPOSIT, "d".repeat(32))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Disbursement transaction must be of type LOAN_DISBURSEMENT");
        assertThatThrownBy(() -> loan.recordDisbursement(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Disbursement transaction cannot be null");
    }

    @Test
    void payoffIsRecordedOnce() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));
        BankTransaction payoff = transaction(TransactionType.LOAN_PAYOFF, "d".repeat(32));

        loan.recordPayoff(payoff);

        assertThat(loan.getPayoffTransaction()).isSameAs(payoff);
        assertThatThrownBy(() -> loan.recordPayoff(transaction(TransactionType.LOAN_PAYOFF, "e".repeat(32))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Loan is already paid off");
    }

    @Test
    void payoffOfAnotherTransactionTypeIsRejected() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));

        assertThatThrownBy(() -> loan.recordPayoff(transaction(TransactionType.LOAN_REPAYMENT, "d".repeat(32))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Payoff transaction must be of type LOAN_PAYOFF");
    }

    @Test
    void installmentsLeftUnpaidByAPayoffArePaidAndOweNothing() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));
        loan.getLedgerAccount().close(Instant.parse("2026-06-15T14:30:00Z"));
        LocalDate muchLater = LocalDate.of(2026, 9, 1);

        assertThat(loan.getInstallments()).allSatisfy(installment -> {
            assertThat(installment.getStatus(muchLater)).isEqualTo(LoanInstallmentStatus.PAID);
            assertThat(installment.getLateFee(muchLater, loanProperties("25.00"))).isEqualByComparingTo("0.00");
            assertThat(installment.getPenaltyInterest(muchLater, loanProperties("25.00"))).isEqualByComparingTo("0.00");
        });
        assertThat(loan.getNextUnpaidInstallment()).isEmpty();
        assertThat(loan.getUnpaidInstallmentsDueBy(muchLater)).isEmpty();
        assertThat(loan.hasOverdueInstallment(muchLater)).isFalse();
    }

    @Test
    void repaymentAccountCanBeChangedToAnotherCurrentAccountInTheLoanCurrency() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));
        Account newAccount = TestFixtures.currentAccount("12345678900988", "d".repeat(32), customer, CurrencyCode.USD);

        loan.changeRepaymentAccount(newAccount);

        assertThat(loan.getRepaymentAccount()).isSameAs(newAccount);
        assertThat(loan.getDisbursementAccount()).isSameAs(account);
    }

    @Test
    void repaymentAccountCannotBeASavingsAccount() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));
        Account savings = Account.createNew("12345678900988", "d".repeat(32), "Savings", AccountType.SAVINGS, customer, CurrencyCode.USD);

        assertThatThrownBy(() -> loan.changeRepaymentAccount(savings))
                .isInstanceOf(InvalidRepaymentAccountException.class)
                .hasMessage("Loans can only be repaid from a current account");
        assertThat(loan.getRepaymentAccount()).isSameAs(account);
    }

    @Test
    void repaymentAccountMustUseTheLoanCurrency() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));
        Account euroAccount = TestFixtures.currentAccount("12345678900988", "d".repeat(32), customer, CurrencyCode.EUR);

        assertThatThrownBy(() -> loan.changeRepaymentAccount(euroAccount))
                .isInstanceOf(InvalidRepaymentAccountException.class)
                .hasMessage("The repayment account must use the loan currency USD");
    }

    @Test
    void repaymentAccountOfAPaidOffLoanCannotBeChanged() {
        Loan loan = loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15));
        loan.getLedgerAccount().close(Instant.parse("2026-06-15T14:30:00Z"));
        Account newAccount = TestFixtures.currentAccount("12345678900988", "d".repeat(32), customer, CurrencyCode.USD);

        assertThatThrownBy(() -> loan.changeRepaymentAccount(newAccount))
                .isInstanceOf(LoanPaidOffException.class);
    }

    @Test
    void principalTooSmallForTheTermIsRejected() {
        assertThatThrownBy(() -> loan(new BigDecimal("0.01"), new BigDecimal("0.12"), 60, LocalDate.of(2026, 1, 15)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Principal is too small for the term");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "100.001"})
    void invalidPrincipalIsRejected(String principal) {
        assertThatThrownBy(() -> loan(new BigDecimal(principal), new BigDecimal("0.12"), 12, LocalDate.of(2026, 1, 15)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-0.01", "1", "0.12345"})
    void invalidAnnualInterestRateIsRejected(String rate) {
        assertThatThrownBy(() -> loan(new BigDecimal("10000.00"), new BigDecimal(rate), 12, LocalDate.of(2026, 1, 15)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void termOfLessThanOneMonthIsRejected(int termMonths) {
        assertThatThrownBy(() -> loan(new BigDecimal("10000.00"), new BigDecimal("0.12"), termMonths, LocalDate.of(2026, 1, 15)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Term must be at least one month");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void invalidLoanReferenceIsRejected(String loanReference) {
        assertThatThrownBy(() -> Loan.createNew(
                loanReference,
                LEDGER_REFERENCE,
                customer,
                account,
                account,
                new BigDecimal("10000.00"),
                new BigDecimal("0.12"),
                12,
                LocalDate.of(2026, 1, 15)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Loan reference must be exactly 32 hexadecimal characters");
    }

    @Test
    void accountsInDifferentCurrenciesAreRejected() {
        Account euroAccount = TestFixtures.currentAccount("12345678900988", "d".repeat(32), customer, CurrencyCode.EUR);

        assertThatThrownBy(() -> Loan.createNew(
                LOAN_REFERENCE,
                LEDGER_REFERENCE,
                customer,
                account,
                euroAccount,
                new BigDecimal("10000.00"),
                new BigDecimal("0.12"),
                12,
                LocalDate.of(2026, 1, 15)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Disbursement and repayment accounts must use the same currency");
    }

    private static BankTransaction transaction(TransactionType type, String reference) {
        return BankTransaction.createNew(new BigDecimal("10000.00"), CurrencyCode.USD, type, reference, null);
    }

    private static void pay(LoanInstallment installment) {
        installment.recordPayment(
                BankTransaction.createNew(installment.getInterestAmount(), CurrencyCode.USD, TransactionType.LOAN_INTEREST, "1".repeat(32), null),
                null,
                null,
                BankTransaction.createNew(installment.getAmount(), CurrencyCode.USD, TransactionType.LOAN_REPAYMENT, "2".repeat(32), null)
        );
    }

    private Loan loan(BigDecimal principal, BigDecimal annualInterestRate, int termMonths, LocalDate disbursedOn) {
        return Loan.createNew(
                LOAN_REFERENCE,
                LEDGER_REFERENCE,
                customer,
                account,
                account,
                principal,
                annualInterestRate,
                termMonths,
                disbursedOn
        );
    }

    private static LoanProperties loanProperties(String lateFee) {
        return new LoanProperties(6, 60, 5, new BigDecimal("0.05"), Map.of(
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
