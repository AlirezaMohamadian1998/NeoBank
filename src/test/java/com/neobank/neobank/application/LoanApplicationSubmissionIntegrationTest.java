package com.neobank.neobank.application;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.audit.AuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.loan.LoanService;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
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
import java.time.Duration;
import java.time.Instant;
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
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class LoanApplicationSubmissionIntegrationTest extends TransactionApiIntegrationTestSupport {

    private static final Instant NOW = Instant.parse("2026-04-15T10:00:00Z");

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private LoanService loanService;

    @BeforeEach
    void fixNow() {
        mutableClock.setInstant(NOW);
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void applyingCreatesAPendingApplicationAtTheTermBandsRateAndPaysNothingOut() throws Exception {
        String reference = referenceOf(apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("LOAN"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.submittedAt").value("2026-04-15T10:00:00Z"))
                .andExpect(jsonPath("$.expiresAt").value("2026-05-15T10:00:00Z"))
                .andExpect(jsonPath("$.decidedAt").doesNotExist())
                .andExpect(jsonPath("$.declineReason").doesNotExist())
                .andExpect(jsonPath("$.loan.currency").value("TRY"))
                .andExpect(jsonPath("$.loan.principal").value(20000.00))
                .andExpect(jsonPath("$.loan.termMonths").value(12))
                .andExpect(jsonPath("$.loan.annualInterestRate").value(0.4499))
                .andExpect(jsonPath("$.loan.disbursementAccountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.loan.loanReference").doesNotExist()));

        assertThat(loanRepository.count()).isZero();
        assertThat(accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow().getBalance())
                .isEqualByComparingTo("0.00");
        assertThat(auditEventRepository.findAll())
                .extracting(AuditEvent::getEventType, AuditEvent::getTargetReference)
                .containsExactly(tuple(AuditEventType.APPLICATION_SUBMITTED, reference));
    }

    @Test
    void aSecondLoanApplicationIsRejectedWhileOneIsPending() throws Exception {
        apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY).andExpect(status().isCreated());

        apply(request("30000.00", 24, account, account), "2".repeat(32))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Application already pending"));

        assertThat(applicationRepository.count()).isOne();
    }

    @Test
    void anExpiredLoanApplicationDoesNotBlockANewOne() throws Exception {
        String expired = referenceOf(apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY));
        mutableClock.setInstant(NOW.plus(Duration.ofDays(30)));

        apply(request("30000.00", 24, account, account), "2".repeat(32))
                .andExpect(status().isCreated());

        getApplication(expired)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));
    }

    @Test
    void applyingTwiceWithTheSameKeyCreatesOneApplication() throws Exception {
        String first = referenceOf(apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY));

        apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.applicationReference").value(first));

        assertThat(applicationRepository.count()).isOne();
    }

    @Test
    void reusingAKeyForADifferentApplicationIsRejected() throws Exception {
        apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY).andExpect(status().isCreated());

        apply(request("30000.00", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isConflict());
    }

    @Test
    void aSavingsAccountIsRejected() throws Exception {
        Account savingsAccount = accountRepository.save(Account.createNew(
                "12345678900988", "c".repeat(32), "Savings", AccountType.SAVINGS, customer, CurrencyCode.TRY
        ));

        apply(request("20000.00", 12, account, savingsAccount), IDEMPOTENCY_KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid loan application"));

        assertThat(applicationRepository.count()).isZero();
    }

    @Test
    void aFrozenAccountIsRejected() throws Exception {
        Account frozenAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));
        freezeAndSave(frozenAccount.getLedgerAccount());

        apply(request("20000.00", 12, account, frozenAccount), IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"));

        assertThat(applicationRepository.count()).isZero();
    }

    @Test
    void aClosedAccountIsRejected() throws Exception {
        Account closedAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));
        Account payoutAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), customer, CurrencyCode.TRY));
        closeAndSave(closedAccount, payoutAccount);

        apply(request("20000.00", 12, closedAccount, account), IDEMPOTENCY_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account closed"));

        assertThat(applicationRepository.count()).isZero();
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

        assertThat(applicationRepository.count()).isZero();
    }

    @ParameterizedTest
    @CsvSource({
            "14999.99, 12",
            "1500000.01, 12",
            "20000.00, 5",
            "20000.00, 61"
    })
    void aPrincipalOrTermOutsideTheBanksRangeIsRejected(String principal, int termMonths) throws Exception {
        apply(request(principal, termMonths, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid loan application"));

        assertThat(applicationRepository.count()).isZero();
    }

    @Test
    void theListIsNewestFirstAndFiltersByStatusAndKind() throws Exception {
        String expired = referenceOf(apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY));
        mutableClock.setInstant(NOW.plus(Duration.ofDays(31)));
        String cancelled = referenceOf(apply(request("25000.00", 12, account, account), "2".repeat(32)));
        cancel(cancelled);
        mutableClock.setInstant(NOW.plus(Duration.ofDays(32)));
        String pending = referenceOf(apply(request("30000.00", 12, account, account), "3".repeat(32)));

        listApplications()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].applicationReference", contains(pending, cancelled, expired)))
                .andExpect(jsonPath("$.content[*].status", contains("PENDING", "CANCELLED", "EXPIRED")));

        listApplications("status", "PENDING")
                .andExpect(jsonPath("$.content[*].applicationReference", contains(pending)));
        listApplications("status", "EXPIRED")
                .andExpect(jsonPath("$.content[*].applicationReference", contains(expired)));
        listApplications("status", "CANCELLED", "status", "EXPIRED")
                .andExpect(jsonPath("$.content[*].applicationReference", contains(cancelled, expired)));
        listApplications("kind", "LOAN")
                .andExpect(jsonPath("$.page.totalElements").value(3));
        listApplications("kind", "CREDIT_CARD")
                .andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void theListShowsOnlyTheCustomersOwnApplications() throws Exception {
        apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY).andExpect(status().isCreated());

        mockMvc.perform(get("/api/applications").with(user("other@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void anotherCustomersApplicationIsNotFound() throws Exception {
        String reference = referenceOf(apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY));

        mockMvc.perform(get("/api/applications/" + reference).with(user("other@example.com")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Application not found"));
    }

    @Test
    void aMalformedReferenceIsRejected() throws Exception {
        getApplication("not-a-reference")
                .andExpect(status().isBadRequest());
    }

    @Test
    void parallelApplicationsLeaveOnlyOnePending() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<?>> submissions = new ArrayList<>();

        try {
            for(String key : List.of("2".repeat(32), "3".repeat(32))) {
                submissions.add(executor.submit(() -> {
                    start.await();
                    return loanService.submitLoanApplication(request("20000.00", 12, account, account), customer.getEmail(), key);
                }));
            }

            start.countDown();

            int created = 0;
            int rejected = 0;

            for(Future<?> submission : submissions) {
                try {
                    submission.get(20, TimeUnit.SECONDS);
                    created++;
                } catch(ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(ApplicationAlreadyPendingException.class);
                    rejected++;
                }
            }

            assertThat(created).isOne();
            assertThat(rejected).isOne();
        } finally {
            executor.shutdownNow();
        }

        assertThat(applicationRepository.count()).isOne();
    }

    private ResultActions apply(LoanApplicationRequest request, String idempotencyKey) throws Exception {
        return mockMvc.perform(post("/api/loan-applications")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(customer.getEmail())).with(csrf()));
    }

    private ResultActions getApplication(String reference) throws Exception {
        return mockMvc.perform(get("/api/applications/" + reference).with(user(customer.getEmail())));
    }

    private ResultActions listApplications(String... params) throws Exception {
        var request = get("/api/applications").with(user(customer.getEmail()));

        for(int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }

        return mockMvc.perform(request);
    }

    // Cancelling has no endpoint yet, so it goes through the entity
    private void cancel(String reference) {
        transactionTemplate.executeWithoutResult(status ->
                applicationRepository.findByApplicationReferenceAndCustomer_Email(reference, customer.getEmail())
                        .orElseThrow()
                        .cancel(mutableClock.instant()));
    }

    private String referenceOf(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString()).get("applicationReference").asString();
    }

    private static LoanApplicationRequest request(String principal, int termMonths, Account disbursementAccount, Account repaymentAccount) {
        return new LoanApplicationRequest(
                new BigDecimal(principal),
                termMonths,
                disbursementAccount.getAccountNumber(),
                repaymentAccount.getAccountNumber()
        );
    }
}
