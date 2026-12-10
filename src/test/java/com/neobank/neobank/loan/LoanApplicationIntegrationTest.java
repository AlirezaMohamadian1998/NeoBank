package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.loan.dto.LoanPreviewResponse;
import com.neobank.neobank.loan.dto.LoanResponse;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class LoanApplicationIntegrationTest extends TransactionApiIntegrationTestSupport {

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private LoanService loanService;

    @BeforeEach
    void fixToday() {
        mutableClock.setInstant(Instant.parse("2026-04-15T10:00:00Z"));
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void applicationPaysThePrincipalOutAndCreatesTheSchedule() throws Exception {
        apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.principal").value(20000.00))
                .andExpect(jsonPath("$.annualInterestRate").value(0.4499))
                .andExpect(jsonPath("$.termMonths").value(12))
                .andExpect(jsonPath("$.outstandingPrincipal").value(20000.00))
                .andExpect(jsonPath("$.nextDueDate").value("2026-05-15"))
                .andExpect(jsonPath("$.overdue").value(false));

        assertThat(balanceOf(account)).isEqualByComparingTo("20000.00");

        transactionTemplate.executeWithoutResult(status -> {
            Loan loan = loanRepository.findAll().getFirst();
            BankTransaction disbursement = loan.getDisbursementTransaction();

            assertThat(loan.getInstallments()).hasSize(12);
            assertThat(loan.getLedgerAccount().getBalance()).isEqualByComparingTo("20000.00");
            assertThat(disbursement.getTransactionType()).isEqualTo(TransactionType.LOAN_DISBURSEMENT);
            assertThat(disbursement.getEntries())
                    .extracting(LedgerEntry::getDirection, entry -> entry.getLedgerAccount().getId())
                    .containsExactlyInAnyOrder(
                            tuple(EntryDirection.DEBIT, loan.getLedgerAccount().getId()),
                            tuple(EntryDirection.CREDIT, account.getLedgerAccount().getId())
                    );
        });
    }

    @ParameterizedTest
    @CsvSource({
            "6, 0.4499",
            "13, 0.4999",
            "60, 0.5499"
    })
    void rateComesFromTheTermBand(int termMonths, double expectedRate) throws Exception {
        apply(request("20000.00", termMonths, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.annualInterestRate").value(expectedRate))
                .andExpect(jsonPath("$.termMonths").value(termMonths));
    }

    @Test
    void previewShowsExactlyWhatTheLoanThenCharges() throws Exception {
        String body = preview("TRY", "23456.78", "24")
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        LoanPreviewResponse preview = objectMapper.readValue(body, LoanPreviewResponse.class);

        assertThat(loanRepository.count()).isZero();

        apply(request("23456.78", 24, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());

        transactionTemplate.executeWithoutResult(status -> {
            Loan loan = loanRepository.findAll().getFirst();
            List<LoanInstallment> installments = loan.getInstallments();
            BigDecimal totalInterest = installments.stream()
                    .map(LoanInstallment::getInterestAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            assertThat(preview.currency()).isEqualTo(CurrencyCode.TRY);
            assertThat(preview.principal()).isEqualByComparingTo(loan.getPrincipal());
            assertThat(preview.termMonths()).isEqualTo(24);
            assertThat(preview.annualInterestRate()).isEqualByComparingTo(loan.getAnnualInterestRate());
            assertThat(preview.installmentAmount()).isEqualByComparingTo(loan.getInstallmentAmount());
            assertThat(preview.lastInstallmentAmount()).isEqualByComparingTo(installments.getLast().getAmount());
            assertThat(preview.totalInterest()).isEqualByComparingTo(totalInterest);
            assertThat(preview.totalRepayment()).isEqualByComparingTo(loan.getPrincipal().add(totalInterest));
        });
    }

    @Test
    void previewAndApplicationRejectTheSameOutOfRangeValues() throws Exception {
        preview("TRY", "14999.99", "12")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Principal must be between 15000.00 and 1500000.00 TRY"));

        preview("TRY", "20000.00", "61")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Term must be between 6 and 60 months"));

        apply(request("20000.00", 61, account, account), "2".repeat(32))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Term must be between 6 and 60 months"));
    }

    @ParameterizedTest
    @CsvSource({
            "XYZ, 20000.00, 12",
            "TRY, 20000.001, 12",
            "TRY, -20000.00, 12",
            "TRY, 20000.00, 0",
            "TRY, 20000.00, twelve"
    })
    void previewRejectsInvalidValues(String currency, String principal, String termMonths) throws Exception {
        preview(currency, principal, termMonths)
                .andExpect(status().isBadRequest());
    }

    @Test
    void previewNeedsEveryValue() throws Exception {
        mockMvc.perform(get("/api/loans/preview")
                        .param("currency", "TRY")
                        .param("principal", "20000.00")
                        .with(user(customer.getEmail())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void installmentsCanBeCollectedFromAnotherCurrentAccount() throws Exception {
        Account repaymentAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));

        apply(request("20000.00", 12, account, repaymentAccount), IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.disbursementAccountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.repaymentAccountNumber").value(repaymentAccount.getAccountNumber()));

        assertThat(balanceOf(account)).isEqualByComparingTo("20000.00");
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo("0.00");
    }

    @Test
    void principalOutsideTheBanksRangeIsRejectedWithTheLimitsInCents() throws Exception {
        apply(request("14999.99", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Principal must be between 15000.00 and 1500000.00 TRY"));
    }

    @Test
    void applyingTwiceWithTheSameKeyPaysOutOnce() throws Exception {
        String loanReference = objectMapper.readValue(
                apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY)
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString(),
                LoanResponse.class
        ).loanReference();

        apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.loanReference").value(loanReference));

        assertThat(loanRepository.count()).isOne();
        assertThat(balanceOf(account)).isEqualByComparingTo("20000.00");
    }

    @Test
    void reusingAKeyForADifferentApplicationIsRejected() throws Exception {
        apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());

        apply(request("30000.00", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Idempotency Conflict"));

        assertThat(loanRepository.count()).isOne();
    }

    @Test
    void savingsAccountIsRejected() throws Exception {
        Account savingsAccount = accountRepository.save(Account.createNew(
                "12345678900988",
                "c".repeat(32),
                "Savings",
                AccountType.SAVINGS,
                customer,
                CurrencyCode.TRY
        ));

        apply(request("20000.00", 12, savingsAccount, account), IDEMPOTENCY_KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid loan application"));

        apply(request("20000.00", 12, account, savingsAccount), IDEMPOTENCY_KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid loan application"));

        assertThat(loanRepository.count()).isZero();
    }

    @Test
    void frozenAccountCannotTakeANewLoan() throws Exception {
        Account frozenAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));
        freezeAndSave(frozenAccount.getLedgerAccount());

        apply(request("20000.00", 12, frozenAccount, account), IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"));

        apply(request("20000.00", 12, account, frozenAccount), IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"));

        assertThat(loanRepository.count()).isZero();
    }

    @Test
    void closedAccountCannotTakeANewLoan() throws Exception {
        Account closedAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));
        Account payoutAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), customer, CurrencyCode.TRY));
        closeAndSave(closedAccount, payoutAccount);

        apply(request("20000.00", 12, closedAccount, account), IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account closed"));

        assertThat(loanRepository.count()).isZero();
    }

    @Test
    void accountsInDifferentCurrenciesAreRejected() throws Exception {
        Account dollarAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.USD));

        apply(request("20000.00", 12, account, dollarAccount), IDEMPOTENCY_KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Disbursement and repayment accounts must use the same currency"));
    }

    @Test
    void anotherCustomersAccountIsNotFound() throws Exception {
        Customer otherCustomer = customerRepository.save(TestFixtures.customer("other@example.com"));
        Account otherAccount = accountRepository.save(
                TestFixtures.currentAccount("98765432100123", "c".repeat(32), otherCustomer, CurrencyCode.TRY));

        apply(request("20000.00", 12, otherAccount, account), IDEMPOTENCY_KEY)
                .andExpect(status().isNotFound());

        assertThat(balanceOf(otherAccount)).isEqualByComparingTo("0.00");
    }

    @ParameterizedTest
    @CsvSource({
            "14999.99, 12",
            "1500000.01, 12",
            "20000.00, 5",
            "20000.00, 61"
    })
    void principalOrTermOutsideTheLimitsIsRejected(String principal, int termMonths) throws Exception {
        apply(request(principal, termMonths, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid loan application"));

        assertThat(loanRepository.count()).isZero();
    }

    @Test
    void principalAndTermAtTheLimitsAreAccepted() throws Exception {
        apply(request("15000.00", 6, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());

        apply(request("1500000.00", 60, account, account), "2".repeat(32))
                .andExpect(status().isCreated());
    }

    @Test
    void thirdActiveLoanIsRejected() throws Exception {
        loanRepository.save(loan("1".repeat(32), "e".repeat(32), LocalDate.of(2026, 4, 1)));
        loanRepository.save(loan("2".repeat(32), "f".repeat(32), LocalDate.of(2026, 4, 1)));

        apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Loan limit reached"));

        assertThat(balanceOf(account)).isEqualByComparingTo("0.00");
    }

    @Test
    void paidOffLoansDoNotCountTowardsTheLimit() throws Exception {
        Loan paidOff = loan("1".repeat(32), "e".repeat(32), LocalDate.of(2026, 4, 1));
        paidOff.getLedgerAccount().close();
        loanRepository.save(paidOff);
        loanRepository.save(loan("2".repeat(32), "f".repeat(32), LocalDate.of(2026, 4, 1)));

        apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());
    }

    @Test
    void customerWithAnOverdueInstallmentCannotTakeANewLoan() throws Exception {
        loanRepository.save(loan("1".repeat(32), "e".repeat(32), LocalDate.of(2026, 3, 1)));

        apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Loan overdue"));
    }

    @Test
    void installmentDueTodayDoesNotBlockANewLoan() throws Exception {
        loanRepository.save(loan("1".repeat(32), "e".repeat(32), LocalDate.of(2026, 3, 15)));

        apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isCreated());
    }

    @Test
    void parallelApplicationsCannotExceedTheLimit() throws Exception {
        loanRepository.save(loan("1".repeat(32), "e".repeat(32), LocalDate.of(2026, 4, 1)));

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<?>> applications = new ArrayList<>();

        try {
            for(String key : List.of("2".repeat(32), "3".repeat(32))) {
                applications.add(executor.submit(() -> {
                    start.await();
                    return loanService.applyForLoan(request("20000.00", 12, account, account), customer.getEmail(), key);
                }));
            }

            start.countDown();

            int created = 0;
            int rejected = 0;

            for(Future<?> application : applications) {
                try {
                    application.get(20, TimeUnit.SECONDS);
                    created++;
                } catch(ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(LoanLimitReachedException.class);
                    rejected++;
                }
            }

            assertThat(created).isOne();
            assertThat(rejected).isOne();
        } finally {
            executor.shutdownNow();
        }

        assertThat(loanRepository.count()).isEqualTo(2);
        assertThat(balanceOf(account)).isEqualByComparingTo("20000.00");
    }

    private ResultActions preview(String currency, String principal, String termMonths) throws Exception {
        return mockMvc.perform(get("/api/loans/preview")
                .param("currency", currency)
                .param("principal", principal)
                .param("termMonths", termMonths)
                .with(user(customer.getEmail())));
    }

    private ResultActions apply(LoanApplicationRequest request, String idempotencyKey) throws Exception {
        return mockMvc.perform(post("/api/loans")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(customer.getEmail())).with(csrf()));
    }

    private static LoanApplicationRequest request(String principal, int termMonths, Account disbursementAccount, Account repaymentAccount) {
        return new LoanApplicationRequest(
                new BigDecimal(principal),
                termMonths,
                disbursementAccount.getAccountNumber(),
                repaymentAccount.getAccountNumber()
        );
    }

    private BigDecimal balanceOf(Account account) {
        return accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow().getBalance();
    }

    private Loan loan(String loanReference, String ledgerReference, LocalDate disbursedOn) {
        return Loan.createNew(
                loanReference,
                ledgerReference,
                customer,
                account,
                account,
                new BigDecimal("20000.00"),
                new BigDecimal("0.4499"),
                12,
                disbursedOn
        );
    }
}
