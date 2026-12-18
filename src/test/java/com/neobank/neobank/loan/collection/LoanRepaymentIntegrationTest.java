package com.neobank.neobank.loan.collection;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanInstallmentStatus;
import com.neobank.neobank.loan.LoanService;
import com.neobank.neobank.loan.collection.dto.LoanRepaymentRequest;
import com.neobank.neobank.loan.collection.dto.LoanRepaymentScope;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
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

@Import(MutableClockConfiguration.class)
class LoanRepaymentIntegrationTest extends TransactionApiIntegrationTestSupport {

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private LoanService loanService;

    @Autowired
    private LoanCollectionService loanCollectionService;

    @Autowired
    private LoanCollectionJob loanCollectionJob;

    private static final BigDecimal LATE_FEE = new BigDecimal("750.00");

    private Account repaymentAccount;

    private String loanReference;

    @BeforeEach
    void applyForALoan() {
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_INCOME,
                LedgerAccount.createNew("9d3c8a21d9e64b5fa2c17e9084bd6d34", LedgerAccountType.INCOME, CurrencyCode.TRY, null, null)
        ));
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.FEE_INCOME,
                LedgerAccount.createNew("5b1e7c42a8f34d0c9e6a2b8d4f7c1e93", LedgerAccountType.INCOME, CurrencyCode.TRY, null, null)
        ));

        repaymentAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));

        mutableClock.setInstant(Instant.parse("2026-01-15T10:00:00Z"));

        loanReference = takeLoan(new LoanApplicationRequest(new BigDecimal("20000.00"), 6, account.getAccountNumber(), repaymentAccount.getAccountNumber()), "9".repeat(32));
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void dueAndOverdueInstallmentsArePaidButNotTheCurrentOne() throws Exception {
        today("2026-03-20T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        pay(LoanRepaymentScope.DUE_AND_OVERDUE, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.overdue").value(false))
                .andExpect(jsonPath("$.nextDueDate").value("2026-04-15"));

        assertThat(isPaid(1)).isTrue();
        assertThat(isPaid(2)).isTrue();
        assertThat(isPaid(3)).isFalse();
        assertThat(balanceOf(repaymentAccount))
                .isEqualByComparingTo(new BigDecimal("10000.00").subtract(amountOf(1)).subtract(LATE_FEE).subtract(penalty(amountOf(1), 33))
                        .subtract(amountOf(2)).subtract(penalty(amountOf(2), 5)));
    }

    @Test
    void loanShowsWhatEachRepaymentScopeWouldTakeToday() throws Exception {
        today("2026-03-20T10:00:00Z");
        BigDecimal dueAndOverdue = amountOf(1).add(LATE_FEE).add(penalty(amountOf(1), 33))
                .add(amountOf(2)).add(penalty(amountOf(2), 5));

        assertThat(shownAmount("dueAndOverdueAmount")).isEqualByComparingTo(dueAndOverdue);
        assertThat(shownAmount("dueOverdueAndCurrentAmount")).isEqualByComparingTo(dueAndOverdue.add(amountOf(3)));
    }

    @ParameterizedTest
    @CsvSource({
            "DUE_AND_OVERDUE, dueAndOverdueAmount",
            "DUE_OVERDUE_AND_CURRENT, dueOverdueAndCurrentAmount"
    })
    void repaymentTakesExactlyTheAmountShownForItsScope(LoanRepaymentScope scope, String field) throws Exception {
        today("2026-03-20T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("20000.00"));
        BigDecimal shown = shownAmount(field);

        pay(scope, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());

        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo(new BigDecimal("20000.00").subtract(shown));
    }

    @Test
    void withNothingDueOnlyPayingAheadHasAnAmount() throws Exception {
        today("2026-02-01T10:00:00Z");

        assertThat(shownAmount("dueAndOverdueAmount")).isEqualByComparingTo("0.00");
        assertThat(shownAmount("dueOverdueAndCurrentAmount")).isEqualByComparingTo(amountOf(1));
    }

    @Test
    void aPaidInstallmentLinksToTheRepaymentThatPaidIt() throws Exception {
        today("2026-02-15T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        pay(LoanRepaymentScope.DUE_AND_OVERDUE, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());

        String repaymentReference = transactionTemplate.execute(status ->
                loanRepository.findAll().getFirst().getInstallments().getFirst().getRepaymentTransaction().getReference());

        mockMvc.perform(get("/api/loans/{loanReference}/installments", loanReference)
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].repaymentTransactionReference").value(repaymentReference))
                .andExpect(jsonPath("$.content[0].paidOn").value("2026-02-15"))
                .andExpect(jsonPath("$.content[0].daysLate").value(0))
                .andExpect(jsonPath("$.content[1].repaymentTransactionReference").isEmpty())
                .andExpect(jsonPath("$.content[1].paidOn").doesNotExist());

        mockMvc.perform(get("/api/transactions/{transactionReference}", repaymentReference)
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("LOAN_REPAYMENT"));
    }

    @Test
    void lateFeeIsPartOfTheAllOrNothingTotal() throws Exception {
        today("2026-03-20T10:00:00Z");
        BigDecimal installmentsOnly = amountOf(1).add(amountOf(2));
        creditAndSave(repaymentAccount, installmentsOnly);

        pay(LoanRepaymentScope.DUE_AND_OVERDUE, IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Insufficient funds"));

        assertThat(isPaid(1)).isFalse();
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo(installmentsOnly);
    }

    @Test
    void installmentDueTodayCanBePaidBeforeItBecomesOverdue() throws Exception {
        today("2026-02-15T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        pay(LoanRepaymentScope.DUE_AND_OVERDUE, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());

        assertThat(isPaid(1)).isTrue();
        assertThat(isPaid(2)).isFalse();
    }

    @Test
    void currentScopeAlsoPaysTheNextInstallment() throws Exception {
        today("2026-03-20T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("20000.00"));

        pay(LoanRepaymentScope.DUE_OVERDUE_AND_CURRENT, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nextDueDate").value("2026-05-15"));

        assertThat(isPaid(1)).isTrue();
        assertThat(isPaid(2)).isTrue();
        assertThat(isPaid(3)).isTrue();
        assertThat(isPaid(4)).isFalse();
    }

    @Test
    void prepaidInstallmentIsSkippedByTheCollectionJob() throws Exception {
        today("2026-02-01T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        pay(LoanRepaymentScope.DUE_OVERDUE_AND_CURRENT, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());

        today("2026-02-15T00:30:00Z");
        loanCollectionJob.collectDueInstallments();

        assertThat(isPaid(1)).isTrue();
        assertThat(isPaid(2)).isFalse();
        assertThat(repaymentCount()).isOne();
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo(new BigDecimal("10000.00").subtract(amountOf(1)));
    }

    @Test
    void onlyOnePeriodCanBePaidAhead() throws Exception {
        today("2026-02-01T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        pay(LoanRepaymentScope.DUE_OVERDUE_AND_CURRENT, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());

        pay(LoanRepaymentScope.DUE_OVERDUE_AND_CURRENT, "2".repeat(32))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Nothing to repay"));

        assertThat(isPaid(2)).isFalse();
    }

    @Test
    void nothingDueIsRejected() throws Exception {
        today("2026-02-01T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        pay(LoanRepaymentScope.DUE_AND_OVERDUE, IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Nothing to repay"));

        assertThat(repaymentCount()).isZero();
    }

    @Test
    void repaymentIsAllOrNothing() throws Exception {
        today("2026-03-20T10:00:00Z");
        BigDecimal funds = amountOf(1).add(new BigDecimal("100.00"));
        creditAndSave(repaymentAccount, funds);

        pay(LoanRepaymentScope.DUE_AND_OVERDUE, IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Insufficient funds"));

        assertThat(isPaid(1)).isFalse();
        assertThat(isPaid(2)).isFalse();
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo(funds);
    }

    @Test
    void frozenRepaymentAccountCannotPayInstallmentsEvenWithTooLittleMoney() throws Exception {
        today("2026-03-20T10:00:00Z");
        freezeAndSave(repaymentAccount.getLedgerAccount());

        pay(LoanRepaymentScope.DUE_AND_OVERDUE, IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"));

        assertThat(isPaid(1)).isFalse();
    }

    @Test
    void heldMoneyCannotPayInstallments() throws Exception {
        today("2026-03-20T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("30000.00"));
        holdAndSave(repaymentAccount.getLedgerAccount(), new BigDecimal("29999.00"));

        pay(LoanRepaymentScope.DUE_AND_OVERDUE, IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Insufficient funds"));

        assertThat(isPaid(1)).isFalse();
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo("30000.00");
    }

    @Test
    void payingTheLastInstallmentsPaysTheLoanOff() throws Exception {
        today("2026-07-15T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("30000.00"));

        pay(LoanRepaymentScope.DUE_AND_OVERDUE, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAID_OFF"))
                .andExpect(jsonPath("$.outstandingPrincipal").value(0.00))
                .andExpect(jsonPath("$.nextDueDate").doesNotExist())
                .andExpect(jsonPath("$.dueAndOverdueAmount").value(0.00))
                .andExpect(jsonPath("$.dueOverdueAndCurrentAmount").value(0.00));

        pay(LoanRepaymentScope.DUE_OVERDUE_AND_CURRENT, "2".repeat(32))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Loan paid off"));
    }

    @Test
    void payingTwiceWithTheSameKeyPaysOnce() throws Exception {
        today("2026-03-20T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        pay(LoanRepaymentScope.DUE_AND_OVERDUE, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());
        pay(LoanRepaymentScope.DUE_AND_OVERDUE, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.loanReference").value(loanReference));

        assertThat(repaymentCount()).isEqualTo(2);
        assertThat(balanceOf(repaymentAccount))
                .isEqualByComparingTo(new BigDecimal("10000.00").subtract(amountOf(1)).subtract(LATE_FEE).subtract(penalty(amountOf(1), 33))
                        .subtract(amountOf(2)).subtract(penalty(amountOf(2), 5)));
    }

    @Test
    void reusingAKeyForAnotherScopeIsRejected() throws Exception {
        today("2026-03-20T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        pay(LoanRepaymentScope.DUE_AND_OVERDUE, IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());
        pay(LoanRepaymentScope.DUE_OVERDUE_AND_CURRENT, IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Idempotency Conflict"));

        assertThat(isPaid(3)).isFalse();
    }

    @Test
    void anotherCustomersLoanIsNotFound() throws Exception {
        Customer otherCustomer = customerRepository.save(TestFixtures.customer("other@example.com"));
        today("2026-03-20T10:00:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        mockMvc.perform(post("/api/loans/{loanReference}/repayments", loanReference)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoanRepaymentRequest(LoanRepaymentScope.DUE_AND_OVERDUE)))
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .with(user(otherCustomer.getEmail())).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Loan not found"));

        assertThat(repaymentCount()).isZero();
    }

    @Test
    void payButtonAndCollectionJobAtTheSameTimeCollectAnInstallmentOnce() throws Exception {
        today("2026-02-15T00:30:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<?> job = executor.submit(() -> {
                start.await();
                loanCollectionJob.collectDueInstallments();
                return null;
            });
            Future<?> payment = executor.submit(() -> {
                start.await();
                try {
                    loanCollectionService.repay(
                            loanReference,
                            new LoanRepaymentRequest(LoanRepaymentScope.DUE_AND_OVERDUE),
                            customer.getEmail(),
                            IDEMPOTENCY_KEY
                    );
                } catch(NothingToRepayException alreadyCollectedByTheJob) {
                    // the job won the race
                }
                return null;
            });

            start.countDown();
            job.get(20, TimeUnit.SECONDS);
            payment.get(20, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(isPaid(1)).isTrue();
        assertThat(repaymentCount()).isOne();
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo(new BigDecimal("10000.00").subtract(amountOf(1)));
    }

    private ResultActions pay(LoanRepaymentScope scope, String idempotencyKey) throws Exception {
        return mockMvc.perform(post("/api/loans/{loanReference}/repayments", loanReference)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoanRepaymentRequest(scope)))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(customer.getEmail())).with(csrf()));
    }

    private BigDecimal shownAmount(String field) throws Exception {
        String body = mockMvc.perform(get("/api/loans/{loanReference}", loanReference)
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return new BigDecimal(objectMapper.readTree(body).get(field).asText());
    }

    private void today(String instant) {
        mutableClock.setInstant(Instant.parse(instant));
    }

    private LoanInstallment installment(int number) {
        return transactionTemplate.execute(status -> loanRepository.findAll().getFirst().getInstallments().get(number - 1));
    }

    private boolean isPaid(int number) {
        return transactionTemplate.execute(status ->
                loanRepository.findAll().getFirst().getInstallments().get(number - 1).getStatus(LocalDate.of(2026, 1, 1)) == LoanInstallmentStatus.PAID);
    }

    private BigDecimal amountOf(int number) {
        return installment(number).getAmount();
    }

    // The loan's 44.99% TRY rate + the 5-point margin, simple interest per day.
    private static BigDecimal penalty(BigDecimal amount, int daysOverdue) {
        return amount.multiply(new BigDecimal("0.4999"))
                .multiply(BigDecimal.valueOf(daysOverdue))
                .divide(BigDecimal.valueOf(365), 2, RoundingMode.HALF_UP);
    }

    private long repaymentCount() {
        return bankTransactionRepository.findAll().stream()
                .filter(transaction -> transaction.getTransactionType() == TransactionType.LOAN_REPAYMENT)
                .count();
    }

    private BigDecimal balanceOf(Account account) {
        return accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow().getBalance();
    }
}
