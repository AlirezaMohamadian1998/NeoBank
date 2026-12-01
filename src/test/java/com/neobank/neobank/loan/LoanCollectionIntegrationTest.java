package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.loan.dto.LoanRepaymentAccountChangeRequest;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.MySqlTestContainerConfiguration;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest
@ActiveProfiles("integration")
@Import({MySqlTestContainerConfiguration.class, MutableClockConfiguration.class})
class LoanCollectionIntegrationTest extends TransactionIntegrationTestSupport {

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private LoanService loanService;

    @Autowired
    private LoanCollectionJob loanCollectionJob;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private static final BigDecimal LATE_FEE = new BigDecimal("750.00");

    private InternalAccount interestIncomeAccount;

    private InternalAccount feeIncomeAccount;

    private Account repaymentAccount;

    private String loanReference;

    @BeforeEach
    void applyForALoan() {
        interestIncomeAccount = internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_INCOME,
                LedgerAccount.createNew("9d3c8a21d9e64b5fa2c17e9084bd6d34", LedgerAccountType.INCOME, CurrencyCode.TRY)
        ));

        feeIncomeAccount = internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.FEE_INCOME,
                LedgerAccount.createNew("5b1e7c42a8f34d0c9e6a2b8d4f7c1e93", LedgerAccountType.INCOME, CurrencyCode.TRY)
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

        assertThat(installment(1).getStatus(LocalDate.of(2026, 2, 15))).isEqualTo(LoanInstallmentStatus.PAID);
        assertThat(installment(2).getStatus(LocalDate.of(2026, 2, 15))).isEqualTo(LoanInstallmentStatus.SCHEDULED);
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

        assertThat(installment(1).getStatus(LocalDate.of(2026, 2, 15))).isEqualTo(LoanInstallmentStatus.DUE);

        runJobAt("2026-02-16T00:30:00Z");

        assertThat(installment(1).getStatus(LocalDate.of(2026, 2, 16))).isEqualTo(LoanInstallmentStatus.OVERDUE);

        creditAndSave(repaymentAccount, installment(1).getAmount());
        runJobAt("2026-02-17T00:30:00Z");

        assertThat(installment(1).getStatus(LocalDate.of(2026, 2, 17))).isEqualTo(LoanInstallmentStatus.PAID);
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo("0.00");
    }

    @Test
    void oldestInstallmentIsCollectedFirstAndCollectionStopsAtTheFirstThatDoesNotFit() {
        creditAndSave(repaymentAccount, installment(1).getAmount().add(LATE_FEE).add(new BigDecimal("100.00")));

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
                .isEqualByComparingTo(new BigDecimal("10000.00").subtract(amount).subtract(LATE_FEE));
        assertThat(ledgerBalanceOf(feeIncomeAccount.getLedgerAccount())).isEqualByComparingTo(LATE_FEE);

        withLoan(loan -> {
            LoanInstallment first = loan.getInstallments().getFirst();

            assertThat(first.getRepaymentTransaction()).isNotNull();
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

    private void runJobAt(String instant) {
        mutableClock.setInstant(Instant.parse(instant));
        loanCollectionJob.collectDueInstallments();
    }

    private LoanInstallment installment(int number) {
        return transactionTemplate.execute(status -> loanRepository.findAll().getFirst().getInstallments().get(number - 1));
    }

    private void withLoan(Consumer<Loan> assertions) {
        transactionTemplate.executeWithoutResult(status -> assertions.accept(loanRepository.findAll().getFirst()));
    }

    private BigDecimal balanceOf(Account account) {
        return accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow().getBalance();
    }

    private BigDecimal ledgerBalanceOf(LedgerAccount ledgerAccount) {
        return ledgerAccountRepository.findById(ledgerAccount.getId()).orElseThrow().getBalance();
    }
}
