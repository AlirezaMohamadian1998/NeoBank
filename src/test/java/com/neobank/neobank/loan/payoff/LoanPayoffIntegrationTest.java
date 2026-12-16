package com.neobank.neobank.loan.payoff;

import com.neobank.neobank.internalaccount.InternalAccountFixtures;
import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanInstallmentStatus;
import com.neobank.neobank.loan.LoanService;
import com.neobank.neobank.loan.collection.LoanCollectionJob;
import com.neobank.neobank.loan.collection.LoanCollectionService;
import com.neobank.neobank.loan.collection.dto.LoanRepaymentRequest;
import com.neobank.neobank.loan.collection.dto.LoanRepaymentScope;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffRequest;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 10,000 USD over 12 months at 9.99%: installments of 879.11, the first with 83.25 interest.
@Import(MutableClockConfiguration.class)
class LoanPayoffIntegrationTest extends TransactionApiIntegrationTestSupport {

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private LoanService loanService;

    @Autowired
    private LoanCollectionService loanCollectionService;

    @Autowired
    private LoanCollectionJob loanCollectionJob;

    @Autowired
    private LoanPayoffService loanPayoffService;

    private InternalAccount interestIncomeAccount;

    private InternalAccount feeIncomeAccount;

    private Account usdAccount;

    private String loanReference;

    @BeforeEach
    void applyForALoan() {
        interestIncomeAccount = internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_INCOME,
                LedgerAccount.createNew("9d3c8a21d9e64b5fa2c17e9084bd6d34", LedgerAccountType.INCOME, CurrencyCode.USD, null, null)
        ));
        feeIncomeAccount = internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.FEE_INCOME,
                LedgerAccount.createNew("5b1e7c42a8f34d0c9e6a2b8d4f7c1e93", LedgerAccountType.INCOME, CurrencyCode.USD, null, null)
        ));

        usdAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.USD));

        today("2026-01-15T10:00:00Z");

        loanReference = loanService.applyForLoan(
                new LoanApplicationRequest(new BigDecimal("10000.00"), 12, usdAccount.getAccountNumber(), usdAccount.getAccountNumber()),
                customer.getEmail(),
                "9".repeat(32)
        ).loanReference();
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void quoteChargesTheCurrentPeriodsInterestInFull() throws Exception {
        today("2026-01-20T10:00:00Z");

        quotePayoff(customer.getEmail())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quoteId").isNotEmpty())
                .andExpect(jsonPath("$.loanReference").value(loanReference))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.overdueAmount").value(0.00))
                .andExpect(jsonPath("$.lateFees").value(0.00))
                .andExpect(jsonPath("$.penaltyInterest").value(0.00))
                .andExpect(jsonPath("$.currentInstallmentAmount").value(879.11))
                .andExpect(jsonPath("$.remainingPrincipalAfterInstallments").value(9204.14))
                .andExpect(jsonPath("$.payoffAmount").value(10083.25))
                .andExpect(jsonPath("$.expiresAt").value("2026-01-21T00:00:00Z"));
    }

    @Test
    void quoteIncludesOverdueInstallmentsWithTheirLateFeeAndPenaltyInterest() throws Exception {
        today("2026-02-25T10:00:00Z");

        // #1 is 10 days overdue: 879.11 × 14.99% ÷ 365 × 10 = 3.61; #2 (76.62 interest) is the current one.
        quotePayoff(customer.getEmail())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.overdueAmount").value(879.11))
                .andExpect(jsonPath("$.lateFees").value(25.00))
                .andExpect(jsonPath("$.penaltyInterest").value(3.61))
                .andExpect(jsonPath("$.currentInstallmentAmount").value(879.11))
                .andExpect(jsonPath("$.remainingPrincipalAfterInstallments").value(8401.65))
                .andExpect(jsonPath("$.payoffAmount").value(10188.48));
    }

    @Test
    void quoteOnADueDateChargesNothingOfTheNextPeriod() throws Exception {
        today("2026-02-15T10:00:00Z");

        quotePayoff(customer.getEmail())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.overdueAmount").value(0.00))
                .andExpect(jsonPath("$.currentInstallmentAmount").value(879.11))
                .andExpect(jsonPath("$.remainingPrincipalAfterInstallments").value(9204.14))
                .andExpect(jsonPath("$.payoffAmount").value(10083.25));
    }

    @Test
    void paidOffLoanCannotBeQuoted() throws Exception {
        creditAndSave(reloaded(usdAccount), new BigDecimal("10000.00"));

        today("2027-01-15T00:30:00Z");
        loanCollectionJob.collectDueInstallments();

        quotePayoff(customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Loan paid off"));
    }

    @Test
    void anotherCustomersLoanIsNotFound() throws Exception {
        Customer otherCustomer = customerRepository.save(TestFixtures.customer("other@example.com"));
        today("2026-01-20T10:00:00Z");

        quotePayoff(otherCustomer.getEmail())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Loan not found"));
    }

    @Test
    void payoffChargesTheCurrentInstallmentAndTheRemainingPrincipalInOneTransactionAndClosesTheLoan() throws Exception {
        today("2026-01-20T10:00:00Z");
        creditAndSave(reloaded(usdAccount), new BigDecimal("1000.00"));

        payOff(quoteId(), null, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAID_OFF"))
                .andExpect(jsonPath("$.outstandingPrincipal").value(0.00))
                .andExpect(jsonPath("$.nextDueDate").doesNotExist())
                .andExpect(jsonPath("$.overdue").value(false));

        assertThat(reloaded(usdAccount).getBalance()).isEqualByComparingTo("916.75");
        assertThat(ledgerBalanceOf(interestIncomeAccount)).isEqualByComparingTo("83.25");
        assertThat(payoffTransactionAmount()).isEqualByComparingTo("10083.25");
        assertThat(countOf(TransactionType.LOAN_REPAYMENT)).isZero();
        assertThat(loanLedgerStatus()).isEqualTo(LedgerAccountStatus.CLOSED);
    }

    @Test
    void payoffWithAnOverdueInstallmentChargesItsLateFeeAndPenaltyInterestInTheSameLine() throws Exception {
        today("2026-02-25T10:00:00Z");
        creditAndSave(reloaded(usdAccount), new BigDecimal("1000.00"));

        payOff(quoteId(), null, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAID_OFF"));

        assertThat(reloaded(usdAccount).getBalance()).isEqualByComparingTo(new BigDecimal("11000.00").subtract(new BigDecimal("10188.48")));
        assertThat(ledgerBalanceOf(feeIncomeAccount)).isEqualByComparingTo("25.00");
        assertThat(ledgerBalanceOf(interestIncomeAccount)).isEqualByComparingTo(new BigDecimal("83.25").add(new BigDecimal("76.62")).add(new BigDecimal("3.61")));
        assertThat(payoffTransactionAmount()).isEqualByComparingTo("10188.48");
        assertThat(countOf(TransactionType.LOAN_REPAYMENT)).isZero();
        transactionTemplate.executeWithoutResult(status -> {
            LoanInstallment first = loanRepository.findAll().getFirst().getInstallments().getFirst();

            assertThat(first.getRepaymentTransaction()).isNull();
            assertThat(first.getLateFeeTransaction().getRequestedAmount()).isEqualByComparingTo("25.00");
            assertThat(first.getPenaltyInterestTransaction().getRequestedAmount()).isEqualByComparingTo("3.61");
        });
    }

    @Test
    void payoffOnADueDateChargesOnlyTheDueInstallmentsInterest() throws Exception {
        today("2026-02-15T10:00:00Z");
        creditAndSave(reloaded(usdAccount), new BigDecimal("1000.00"));

        payOff(quoteId(), null, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());

        assertThat(ledgerBalanceOf(interestIncomeAccount)).isEqualByComparingTo("83.25");
        assertThat(payoffTransactionAmount()).isEqualByComparingTo("10083.25");
        assertThat(countOf(TransactionType.LOAN_REPAYMENT)).isZero();
    }

    @Test
    void payoffAfterPrepayingTheCurrentInstallmentChargesOnlyThePrincipal() throws Exception {
        today("2026-02-01T10:00:00Z");
        creditAndSave(reloaded(usdAccount), new BigDecimal("1000.00"));
        loanCollectionService.repay(
                loanReference,
                new LoanRepaymentRequest(LoanRepaymentScope.DUE_OVERDUE_AND_CURRENT),
                customer.getEmail(),
                "8".repeat(32)
        );

        quotePayoff(customer.getEmail())
                .andExpect(jsonPath("$.currentInstallmentAmount").value(0.00))
                .andExpect(jsonPath("$.payoffAmount").value(9204.14));

        payOff(quoteId(), null, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAID_OFF"));

        assertThat(reloaded(usdAccount).getBalance()).isEqualByComparingTo("916.75");
        assertThat(payoffTransactionAmount()).isEqualByComparingTo("9204.14");
        assertThat(countOf(TransactionType.LOAN_REPAYMENT)).isOne();

        mockMvc.perform(get("/api/loans/{loanReference}/installments", loanReference)
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].repaymentTransactionReference").isNotEmpty())
                .andExpect(jsonPath("$.content[1].status").value("PAID"))
                .andExpect(jsonPath("$.content[1].repaymentTransactionReference").isEmpty());
    }

    @Test
    void anotherOwnCurrentAccountCanPayOffWithoutBecomingTheRepaymentAccount() throws Exception {
        Account otherAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), customer, CurrencyCode.USD));
        creditAndSave(otherAccount, new BigDecimal("20000.00"));
        today("2026-01-20T10:00:00Z");

        payOff(quoteId(), otherAccount.getAccountNumber(), IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAID_OFF"))
                .andExpect(jsonPath("$.repaymentAccountNumber").value(usdAccount.getAccountNumber()));

        assertThat(reloaded(otherAccount).getBalance()).isEqualByComparingTo(new BigDecimal("20000.00").subtract(new BigDecimal("10083.25")));
        assertThat(reloaded(usdAccount).getBalance()).isEqualByComparingTo("10000.00");
    }

    @Test
    void payoffAccountMustBeAnOwnCurrentAccountInTheLoanCurrency() throws Exception {
        Account euroAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), customer, CurrencyCode.EUR));
        today("2026-01-20T10:00:00Z");
        String quoteId = quoteId();

        payOff(quoteId, euroAccount.getAccountNumber(), IDEMPOTENCY_KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid repayment account"));

        payOff(quoteId, "99999999999999", "2".repeat(32))
                .andExpect(status().isNotFound());

        assertThat(loanLedgerStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void payoffAccountCannotBeASavingsAccount() throws Exception {
        Account savingsAccount = accountRepository.save(
                Account.createNew("12345678900989", "d".repeat(32), "Savings", AccountType.SAVINGS, customer, CurrencyCode.USD));
        creditAndSave(savingsAccount, new BigDecimal("20000.00"));
        today("2026-01-20T10:00:00Z");

        payOff(quoteId(), savingsAccount.getAccountNumber(), IDEMPOTENCY_KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid repayment account"));

        assertThat(reloaded(savingsAccount).getBalance()).isEqualByComparingTo("20000.00");
        assertThat(loanLedgerStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void anotherCustomersAccountCannotPayOffTheLoan() throws Exception {
        Customer otherCustomer = customerRepository.save(TestFixtures.customer("other@example.com"));
        Account otherCustomersAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), otherCustomer, CurrencyCode.USD));
        creditAndSave(otherCustomersAccount, new BigDecimal("20000.00"));
        today("2026-01-20T10:00:00Z");

        payOff(quoteId(), otherCustomersAccount.getAccountNumber(), IDEMPOTENCY_KEY)
                .andExpect(status().isNotFound());

        assertThat(reloaded(otherCustomersAccount).getBalance()).isEqualByComparingTo("20000.00");
        assertThat(loanLedgerStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void quoteIsStaleOnceTheLoanChanges() throws Exception {
        today("2026-01-20T10:00:00Z");
        creditAndSave(reloaded(usdAccount), new BigDecimal("1000.00"));
        String quoteId = quoteId();

        loanCollectionService.repay(
                loanReference,
                new LoanRepaymentRequest(LoanRepaymentScope.DUE_OVERDUE_AND_CURRENT),
                customer.getEmail(),
                "8".repeat(32)
        );

        payOff(quoteId, null, IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Payoff quote expired"));
    }

    @Test
    void quoteExpiresAtMidnight() throws Exception {
        today("2026-01-20T10:00:00Z");
        creditAndSave(reloaded(usdAccount), new BigDecimal("1000.00"));
        String quoteId = quoteId();

        today("2026-01-21T00:00:01Z");

        payOff(quoteId, null, IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Payoff quote expired"));

        payOff("unknown-quote", null, "2".repeat(32))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Payoff quote expired"));
    }

    @Test
    void payoffIsAllOrNothing() throws Exception {
        today("2026-01-20T10:00:00Z");

        payOff(quoteId(), null, IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Insufficient funds"));

        assertThat(reloaded(usdAccount).getBalance()).isEqualByComparingTo("10000.00");
        assertThat(countOf(TransactionType.LOAN_REPAYMENT)).isZero();
        assertThat(loanLedgerStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void frozenAccountCannotPayOffTheLoanEvenWithTooLittleMoney() throws Exception {
        today("2026-01-20T10:00:00Z");
        freezeAndSave(reloaded(usdAccount).getLedgerAccount());

        payOff(quoteId(), null, IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"));

        assertThat(loanLedgerStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void heldMoneyCannotPayOffTheLoan() throws Exception {
        today("2026-01-20T10:00:00Z");
        creditAndSave(reloaded(usdAccount), new BigDecimal("1000.00"));
        holdAndSave(reloaded(usdAccount).getLedgerAccount(), new BigDecimal("1000.00"));

        payOff(quoteId(), null, IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Insufficient funds"));

        assertThat(reloaded(usdAccount).getBalance()).isEqualByComparingTo("11000.00");
        assertThat(loanLedgerStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void payingOffTwiceWithTheSameKeyPaysOnce() throws Exception {
        today("2026-01-20T10:00:00Z");
        creditAndSave(reloaded(usdAccount), new BigDecimal("1000.00"));
        String quoteId = quoteId();

        payOff(quoteId, null, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());
        payOff(quoteId, null, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAID_OFF"));
        payOff(quoteId, null, "2".repeat(32))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Loan paid off"));

        assertThat(countOf(TransactionType.LOAN_PAYOFF)).isOne();
        assertThat(reloaded(usdAccount).getBalance()).isEqualByComparingTo("916.75");
    }

    @Test
    void paidOffLoanIsNoLongerCollectedOrOverdueAndDoesNotBlockANewLoan() throws Exception {
        today("2026-01-20T10:00:00Z");
        creditAndSave(reloaded(usdAccount), new BigDecimal("1000.00"));
        payOff(quoteId(), null, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());

        today("2026-04-01T00:30:00Z");
        loanCollectionJob.collectDueInstallments();

        assertThat(countOf(TransactionType.LOAN_REPAYMENT)).isZero();
        assertThat(loanService.getInstallments(loanReference, customer.getEmail(), PageRequest.of(0, 12)))
                .allSatisfy(installment -> {
                    assertThat(installment.status()).isEqualTo(LoanInstallmentStatus.PAID);
                    assertThat(installment.lateFee()).isEqualByComparingTo("0.00");
                    assertThat(installment.penaltyInterest()).isEqualByComparingTo("0.00");
                })
                .extracting(LoanInstallmentResponse::installmentNumber)
                .hasSize(12);

        loanService.applyForLoan(
                new LoanApplicationRequest(new BigDecimal("1000.00"), 6, usdAccount.getAccountNumber(), usdAccount.getAccountNumber()),
                customer.getEmail(),
                "7".repeat(32)
        );

        assertThat(loanRepository.count()).isEqualTo(2);
    }

    @Test
    void payoffAndTheCollectionJobAtTheSameTimeChargeTheCustomerOnlyOnce() throws Exception {
        today("2026-02-15T00:30:00Z");
        creditAndSave(reloaded(usdAccount), new BigDecimal("20000.00"));
        BigDecimal balanceBefore = reloaded(usdAccount).getBalance();
        String quoteId = quoteId();

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> job = executor.submit(() -> {
                start.await();
                loanCollectionJob.collectDueInstallments();
                return null;
            });
            Future<?> payoff = executor.submit(() -> {
                start.await();
                try {
                    loanPayoffService.payOff(loanReference, new LoanPayoffRequest(quoteId, null), customer.getEmail(), IDEMPOTENCY_KEY);
                } catch (LoanPayoffQuoteExpiredException jobCollectedFirst) {
                    // the job won the race, so the quote no longer matches the loan
                }
                return null;
            });

            start.countDown();
            job.get(20, TimeUnit.SECONDS);
            payoff.get(20, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        List<BankTransaction> charges = bankTransactionRepository.findAll().stream()
                .filter(transaction -> transaction.getTransactionType() == TransactionType.LOAN_PAYOFF
                        || transaction.getTransactionType() == TransactionType.LOAN_REPAYMENT)
                .toList();
        assertThat(charges).hasSize(1);
        assertThat(reloaded(usdAccount).getBalance())
                .isEqualByComparingTo(balanceBefore.subtract(charges.getFirst().getRequestedAmount()));
    }

    private String quoteId() throws Exception {
        String body = quotePayoff(customer.getEmail()).andReturn().getResponse().getContentAsString();

        return objectMapper.readTree(body).get("quoteId").asString();
    }

    private ResultActions quotePayoff(String email) throws Exception {
        return mockMvc.perform(post("/api/loans/{loanReference}/payoff-quotes", loanReference)
                .with(user(email)).with(csrf()));
    }

    private ResultActions payOff(String quoteId, String payoffAccountNumber, String idempotencyKey) throws Exception {
        return mockMvc.perform(post("/api/loans/{loanReference}/payoff", loanReference)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoanPayoffRequest(quoteId, payoffAccountNumber)))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(customer.getEmail())).with(csrf()));
    }

    private Account reloaded(Account account) {
        return accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow();
    }

    private BigDecimal ledgerBalanceOf(InternalAccount internalAccount) {
        return InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccount.getLedgerAccount());
    }

    private BigDecimal payoffTransactionAmount() {
        return transactionTemplate.execute(status ->
                loanRepository.findAll().getFirst().getPayoffTransaction().getRequestedAmount());
    }

    private LedgerAccountStatus loanLedgerStatus() {
        return transactionTemplate.execute(status ->
                loanRepository.findAll().getFirst().getLedgerAccount().getStatus());
    }

    private long countOf(TransactionType type) {
        return bankTransactionRepository.findAll().stream()
                .filter(transaction -> transaction.getTransactionType() == type)
                .count();
    }

    private void today(String instant) {
        mutableClock.setInstant(Instant.parse(instant));
    }
}
