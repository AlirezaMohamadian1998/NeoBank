package com.neobank.neobank.loan.collection;

import java.util.List;
import java.util.Comparator;
import tools.jackson.databind.ObjectMapper;
import com.neobank.neobank.loan.LoanProperties;
import com.neobank.neobank.outbox.OutboxEventRepository;
import com.neobank.neobank.outbox.OutboxEvent;
import com.neobank.neobank.internalaccount.InternalAccountFixtures;
import com.neobank.neobank.account.Account;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanInstallmentStatus;
import com.neobank.neobank.loan.LoanService;
import com.neobank.neobank.loan.LoanStatus;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.loan.dto.LoanRepaymentAccountChangeRequest;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.TransactionIntegrationTestSupport;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest
@ActiveProfiles("integration")
@Import({PostgresTestContainerConfiguration.class, MutableClockConfiguration.class})
class LoanCollectionIntegrationTest extends TransactionIntegrationTestSupport {

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private LoanService loanService;

    @Autowired
    private LoanCollectionJob loanCollectionJob;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private LoanProperties loanProperties;

    @Autowired
    private ObjectMapper objectMapper;

    private static final BigDecimal LATE_FEE = new BigDecimal("750.00");

    private InternalAccount interestIncomeAccount;

    private InternalAccount feeIncomeAccount;

    private Account repaymentAccount;

    private String loanReference;

    @BeforeEach
    void applyForALoan() {
        outboxEventRepository.deleteAll();

        interestIncomeAccount = internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_INCOME,
                LedgerAccount.createNew("9d3c8a21d9e64b5fa2c17e9084bd6d34", LedgerAccountType.INCOME, CurrencyCode.TRY, null, null)
        ));

        feeIncomeAccount = internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.FEE_INCOME,
                LedgerAccount.createNew("5b1e7c42a8f34d0c9e6a2b8d4f7c1e93", LedgerAccountType.INCOME, CurrencyCode.TRY, null, null)
        ));

        repaymentAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));

        mutableClock.setInstant(Instant.parse("2026-01-15T10:00:00Z"));

        loanReference = loanService.applyForLoan(
                new LoanApplicationRequest(
                        new BigDecimal("20000.00"),
                        6,
                        account.getAccountNumber(),
                        repaymentAccount.getAccountNumber()
                ),
                customer.getEmail(),
                IDEMPOTENCY_KEY
        ).loanReference();
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void installmentIsCollectedOnItsDueDate() {
        BigDecimal amount = installment(1).getAmount();
        BigDecimal interest = installment(1).getInterestAmount();
        BigDecimal principalPart = installment(1).getPrincipalAmount();
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        runJobAt("2026-02-15T00:30:00Z");

        assertThat(statusOf(1, LocalDate.of(2026, 2, 15))).isEqualTo(LoanInstallmentStatus.PAID);
        assertThat(statusOf(2, LocalDate.of(2026, 2, 15))).isEqualTo(LoanInstallmentStatus.SCHEDULED);
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo(new BigDecimal("10000.00").subtract(amount));
        assertThat(ledgerBalanceOf(interestIncomeAccount.getLedgerAccount())).isEqualByComparingTo(interest);

        withLoan(loan -> {
            LoanInstallment first = loan.getInstallments().getFirst();

            assertThat(loan.getOutstandingPrincipal()).isEqualByComparingTo(new BigDecimal("20000.00").subtract(principalPart));
            assertThat(first.getInterestTransaction().getTransactionType()).isEqualTo(TransactionType.LOAN_INTEREST);
            assertThat(first.getInterestTransaction().getRequestedAmount()).isEqualByComparingTo(interest);
            assertThat(first.getRepaymentTransaction().getTransactionType()).isEqualTo(TransactionType.LOAN_REPAYMENT);
            assertThat(first.getRepaymentTransaction().getRequestedAmount()).isEqualByComparingTo(amount);
        });
    }

    @Test
    void nothingIsCollectedBeforeTheDueDate() {
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        runJobAt("2026-02-14T00:30:00Z");

        assertThat(installment(1).getRepaymentTransaction()).isNull();
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo("10000.00");
    }

    @Test
    void shortFundsLeaveTheInstallmentDueThenOverdueUntilTheAccountIsFunded() {
        runJobAt("2026-02-15T00:30:00Z");

        assertThat(statusOf(1, LocalDate.of(2026, 2, 15))).isEqualTo(LoanInstallmentStatus.DUE);

        runJobAt("2026-02-16T00:30:00Z");

        assertThat(statusOf(1, LocalDate.of(2026, 2, 16))).isEqualTo(LoanInstallmentStatus.OVERDUE);

        creditAndSave(repaymentAccount, installment(1).getAmount().add(penalty(installment(1).getAmount(), 2)));
        runJobAt("2026-02-17T00:30:00Z");

        assertThat(statusOf(1, LocalDate.of(2026, 2, 17))).isEqualTo(LoanInstallmentStatus.PAID);
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo("0.00");
    }

    @Test
    void frozenRepaymentAccountMissesTheCollectionAndTheInstallmentGoesOverdue() {
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));
        freezeAndSave(repaymentAccount.getLedgerAccount());

        runJobAt("2026-02-15T00:30:00Z");
        runJobAt("2026-02-16T00:30:00Z");

        assertThat(statusOf(1, LocalDate.of(2026, 2, 16))).isEqualTo(LoanInstallmentStatus.OVERDUE);
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo("10000.00");
    }

    @Test
    void aShortBalanceRecordsOneFailedCollectionPerInstallment() {
        BigDecimal amount = installment(1).getAmount();

        runJobAt("2026-02-15T00:30:00Z");
        runJobAt("2026-02-16T00:30:00Z");

        assertThat(failedCollections()).singleElement().satisfies(event -> {
            assertThat(event.loanReference()).isEqualTo(loanReference);
            assertThat(event.recipientEmail()).isEqualTo(customer.getEmail());
            assertThat(event.dueDate()).isEqualTo(LocalDate.of(2026, 2, 15));
            assertThat(event.reason()).isEqualTo(CollectionFailureReason.INSUFFICIENT_FUNDS);
            assertThat(event.amountNeeded()).isEqualByComparingTo(amount);
            assertThat(event.currency()).isEqualTo(CurrencyCode.TRY);
            assertThat(event.repaymentAccountName()).isEqualTo(repaymentAccount.getName());
            assertThat(event.repaymentAccountLastFour()).isEqualTo("0988");
        });
        assertThat(installment(1).getFailedCollectionAt()).isEqualTo(LocalDate.of(2026, 2, 15));
    }

    @Test
    void anInstallmentFallingDueWhileAnEarlierIsOverdueFailsTooAndTheAmountNeededCoversBoth() {
        runJobAt("2026-02-15T00:30:00Z");
        runJobAt("2026-03-15T00:30:00Z");

        LocalDate today = LocalDate.of(2026, 3, 15);
        BigDecimal bothWithCharges = transactionTemplate.execute(status -> loanRepository.findAll().getFirst()
                .getUnpaidInstallmentsDueBy(today).stream()
                .map(installment -> installment.getAmountToCollect(today, loanProperties))
                .reduce(BigDecimal.ZERO, BigDecimal::add));

        assertThat(failedCollections()).hasSize(2).last().satisfies(event -> {
            assertThat(event.dueDate()).isEqualTo(today);
            assertThat(event.amountNeeded()).isEqualByComparingTo(bothWithCharges);
        });
        assertThat(installment(2).getFailedCollectionAt()).isEqualTo(today);
    }

    @Test
    void onlyTheInstallmentsTheRunCouldNotCollectFail() {
        BigDecimal amount = installment(1).getAmount();
        creditAndSave(repaymentAccount, amount.add(LATE_FEE).add(penalty(amount, 28)));

        runJobAt("2026-03-15T00:30:00Z");

        assertThat(installment(1).getFailedCollectionAt()).isNull();
        assertThat(failedCollections()).singleElement().satisfies(event -> {
            assertThat(event.dueDate()).isEqualTo(LocalDate.of(2026, 3, 15));
            assertThat(event.amountNeeded()).isEqualByComparingTo(installment(2).getAmount());
        });
    }

    @Test
    void aFrozenRepaymentAccountRecordsAFailedCollectionWithItsReason() {
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));
        freezeAndSave(repaymentAccount.getLedgerAccount());

        runJobAt("2026-02-15T00:30:00Z");

        assertThat(failedCollections()).singleElement()
                .satisfies(event -> assertThat(event.reason()).isEqualTo(CollectionFailureReason.ACCOUNT_FROZEN));
    }

    @Test
    void aCollectedInstallmentRecordsNoFailedCollection() {
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        runJobAt("2026-02-15T00:30:00Z");

        assertThat(failedCollections()).isEmpty();
    }

    @Test
    void heldMoneyIsNotCollected() {
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));
        holdAndSave(
                repaymentAccount.getLedgerAccount(),
                new BigDecimal("10000.00").subtract(installment(1).getAmount()).add(new BigDecimal("0.01"))
        );

        runJobAt("2026-02-15T00:30:00Z");

        assertThat(statusOf(1, LocalDate.of(2026, 2, 15))).isEqualTo(LoanInstallmentStatus.DUE);
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo("10000.00");
    }

    @Test
    void oldestInstallmentIsCollectedFirstAndCollectionStopsAtTheFirstThatDoesNotFit() {
        BigDecimal amount = installment(1).getAmount();
        creditAndSave(repaymentAccount, amount.add(LATE_FEE).add(penalty(amount, 28)).add(new BigDecimal("100.00")));

        runJobAt("2026-03-15T00:30:00Z");

        assertThat(installment(1).getRepaymentTransaction()).isNotNull();
        assertThat(installment(2).getRepaymentTransaction()).isNull();
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo("100.00");
    }

    @Test
    void collectingTheLastInstallmentPaysTheLoanOff() {
        creditAndSave(repaymentAccount, new BigDecimal("30000.00"));

        runJobAt("2026-07-15T00:30:00Z");

        withLoan(loan -> {
            assertThat(loan.getInstallments()).allSatisfy(installment ->
                    assertThat(installment.getRepaymentTransaction()).isNotNull());
            assertThat(loan.getStatus()).isEqualTo(LoanStatus.PAID_OFF);
            assertThat(loan.getLedgerAccount().getStatus()).isEqualTo(LedgerAccountStatus.CLOSED);
            assertThat(loan.getOutstandingPrincipal()).isEqualByComparingTo("0.00");
        });
    }

    @Test
    void paidOffLoanIsNotPickedUpAgain() {
        creditAndSave(repaymentAccount, new BigDecimal("30000.00"));
        runJobAt("2026-07-15T00:30:00Z");

        assertThat(loanRepository.findIdsWithInstallmentDueBy(LocalDate.of(2026, 8, 15))).isEmpty();
    }

    @Test
    void runningTheJobTwiceCollectsAnInstallmentOnce() {
        BigDecimal amount = installment(1).getAmount();
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        runJobAt("2026-02-15T00:30:00Z");
        runJobAt("2026-02-15T09:00:00Z");

        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo(new BigDecimal("10000.00").subtract(amount));
        assertThat(bankTransactionRepository.findAll())
                .filteredOn(transaction -> transaction.getTransactionType() == TransactionType.LOAN_REPAYMENT)
                .hasSize(1);
    }

    @Test
    void changedRepaymentAccountIsUsedFromTheNextCollection() {
        Account newRepaymentAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), customer, CurrencyCode.TRY));
        creditAndSave(newRepaymentAccount, new BigDecimal("10000.00"));

        loanService.changeRepaymentAccount(
                loanReference,
                new LoanRepaymentAccountChangeRequest(newRepaymentAccount.getAccountNumber()),
                customer.getEmail()
        );
        runJobAt("2026-02-15T00:30:00Z");

        assertThat(installment(1).getRepaymentTransaction()).isNotNull();
        assertThat(balanceOf(newRepaymentAccount)).isEqualByComparingTo(new BigDecimal("10000.00").subtract(installment(1).getAmount()));
    }

    @Test
    void installmentPaidWithinTheGracePeriodOwesNoLateFee() {
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        runJobAt("2026-02-20T00:30:00Z");

        assertThat(installment(1).getRepaymentTransaction()).isNotNull();
        assertThat(installment(1).getLateFeeTransaction()).isNull();
        assertThat(ledgerBalanceOf(feeIncomeAccount.getLedgerAccount())).isEqualByComparingTo("0.00");
    }

    @Test
    void lateFeeIsCollectedWithAnInstallmentPaidAfterTheGracePeriod() {
        BigDecimal amount = installment(1).getAmount();
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        runJobAt("2026-02-21T00:30:00Z");

        assertThat(balanceOf(repaymentAccount))
                .isEqualByComparingTo(new BigDecimal("10000.00").subtract(amount).subtract(LATE_FEE).subtract(penalty(amount, 6)));
        assertThat(ledgerBalanceOf(feeIncomeAccount.getLedgerAccount())).isEqualByComparingTo(LATE_FEE);

        withLoan(loan -> {
            LoanInstallment first = loan.getInstallments().getFirst();

            assertThat(first.getRepaymentTransaction().getRequestedAmount())
                    .isEqualByComparingTo(amount.add(LATE_FEE).add(penalty(amount, 6)));
            assertThat(first.getLateFeeTransaction().getTransactionType()).isEqualTo(TransactionType.LOAN_LATE_FEE);
            assertThat(first.getLateFeeTransaction().getRequestedAmount()).isEqualByComparingTo(LATE_FEE);
        });
    }

    @Test
    void installmentIsNotCollectedWithoutTheMoneyForItsLateFee() {
        creditAndSave(repaymentAccount, installment(1).getAmount());

        runJobAt("2026-02-21T00:30:00Z");

        assertThat(installment(1).getRepaymentTransaction()).isNull();
        assertThat(installment(1).getLateFeeTransaction()).isNull();
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo(installment(1).getAmount());
    }

    @Test
    void installmentsShowTheLateFeeOwedAndThenCollected() {
        runJobAt("2026-02-21T00:30:00Z");

        assertThat(loanService.getInstallments(loanReference, customer.getEmail(), PageRequest.of(0, 2)))
                .extracting(LoanInstallmentResponse::lateFee)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(LATE_FEE, BigDecimal.ZERO);

        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));
        runJobAt("2026-03-01T00:30:00Z");

        assertThat(loanService.getInstallments(loanReference, customer.getEmail(), PageRequest.of(0, 1)))
                .extracting(LoanInstallmentResponse::lateFee, LoanInstallmentResponse::status)
                .containsExactly(tuple(LATE_FEE, LoanInstallmentStatus.PAID));
    }

    @Test
    void penaltyInterestIsCollectedForEachDayOverdue() {
        BigDecimal amount = installment(1).getAmount();
        BigDecimal interest = installment(1).getInterestAmount();
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        runJobAt("2026-02-18T00:30:00Z");

        assertThat(balanceOf(repaymentAccount))
                .isEqualByComparingTo(new BigDecimal("10000.00").subtract(amount).subtract(penalty(amount, 3)));
        assertThat(ledgerBalanceOf(interestIncomeAccount.getLedgerAccount()))
                .isEqualByComparingTo(interest.add(penalty(amount, 3)));

        withLoan(loan -> {
            LoanInstallment first = loan.getInstallments().getFirst();

            assertThat(first.getLateFeeTransaction()).isNull();
            assertThat(first.getPenaltyInterestTransaction().getTransactionType()).isEqualTo(TransactionType.LOAN_PENALTY_INTEREST);
            assertThat(first.getPenaltyInterestTransaction().getRequestedAmount()).isEqualByComparingTo(penalty(amount, 3));
        });
    }

    @Test
    void eachOverdueInstallmentPaysItsOwnPenaltyInterest() {
        BigDecimal amount = installment(1).getAmount();
        creditAndSave(repaymentAccount, new BigDecimal("20000.00"));

        runJobAt("2026-05-01T00:30:00Z");

        BigDecimal penalties = penalty(amount, 75).add(penalty(amount, 47)).add(penalty(amount, 16));

        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo(new BigDecimal("20000.00")
                .subtract(amount.multiply(BigDecimal.valueOf(3)))
                .subtract(LATE_FEE.multiply(BigDecimal.valueOf(3)))
                .subtract(penalties));

        withLoan(loan -> assertThat(loan.getInstallments().subList(0, 3))
                .extracting(installment -> installment.getPenaltyInterestTransaction().getRequestedAmount())
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(penalty(amount, 75), penalty(amount, 47), penalty(amount, 16)));
    }

    @Test
    void installmentsShowThePenaltyInterestOwedSoFar() {
        BigDecimal amount = installment(1).getAmount();

        runJobAt("2026-02-25T00:30:00Z");

        assertThat(loanService.getInstallments(loanReference, customer.getEmail(), PageRequest.of(0, 2)))
                .extracting(LoanInstallmentResponse::penaltyInterest)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(penalty(amount, 10), BigDecimal.ZERO);
    }

    // The loan's 44.99% TRY rate + the 5-point margin, simple interest per day.
    private static BigDecimal penalty(BigDecimal amount, int daysOverdue) {
        return amount.multiply(new BigDecimal("0.4999"))
                .multiply(BigDecimal.valueOf(daysOverdue))
                .divide(BigDecimal.valueOf(365), 2, RoundingMode.HALF_UP);
    }

    private void runJobAt(String instant) {
        mutableClock.setInstant(Instant.parse(instant));
        loanCollectionJob.collectDueInstallments();
    }

    private LoanInstallmentStatus statusOf(int number, LocalDate date) {
        return transactionTemplate.execute(status -> loanRepository.findAll().getFirst().getInstallments().get(number - 1).getStatus(date));
    }

    private LoanInstallment installment(int number) {
        return transactionTemplate.execute(status -> loanRepository.findAll().getFirst().getInstallments().get(number - 1));
    }

    private List<CollectionFailed> failedCollections() {
        return outboxEventRepository.findAll().stream()
                .filter(event -> event.getType().equals(CollectionFailed.TYPE))
                .sorted(Comparator.comparing(OutboxEvent::getPosition))
                .map(event -> objectMapper.readValue(event.getPayload(), CollectionFailed.class))
                .toList();
    }

    private void withLoan(Consumer<Loan> assertions) {
        transactionTemplate.executeWithoutResult(status -> assertions.accept(loanRepository.findAll().getFirst()));
    }

    private BigDecimal balanceOf(Account account) {
        return accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow().getBalance();
    }

    private BigDecimal ledgerBalanceOf(LedgerAccount ledgerAccount) {
        return InternalAccountFixtures.projectedBalance(jdbcTemplate, ledgerAccount);
    }
}
