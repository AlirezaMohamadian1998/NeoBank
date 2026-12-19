package com.neobank.neobank.application;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.audit.AdminAuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.outbox.OutboxEvent;
import com.neobank.neobank.outbox.OutboxEventRepository;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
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
class AdminLoanApprovalIntegrationTest extends TransactionApiIntegrationTestSupport {

    private static final String ADMIN_PRINCIPAL = "admin:admin@neobank.test";

    private static final RequestPostProcessor ADMIN = user(ADMIN_PRINCIPAL).roles("ADMIN");

    private static final Instant SUBMITTED_AT = Instant.parse("2026-04-15T10:00:00Z");

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ApplicationService applicationService;

    @BeforeEach
    void fixNow() {
        mutableClock.setInstant(SUBMITTED_AT);
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void approvingPaysTheLoanOutAndStartsTheScheduleOnTheApprovalDay() throws Exception {
        String reference = applyForLoan(account, IDEMPOTENCY_KEY);
        mutableClock.setInstant(Instant.parse("2026-04-20T09:00:00Z"));

        String loanReference = objectMapper.readTree(approve(reference)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("APPROVED"))
                        .andExpect(jsonPath("$.decidedAt").value("2026-04-20T09:00:00Z"))
                        .andExpect(jsonPath("$.decidedBy").value("admin@neobank.test"))
                        .andExpect(jsonPath("$.declineReason").doesNotExist())
                        .andExpect(jsonPath("$.declinedAutomatically").doesNotExist())
                        .andReturn().getResponse().getContentAsString())
                .get("loan").get("loanReference").asString();

        mockMvc.perform(get("/api/loans/{loanReference}", loanReference).with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principal").value(20000.00))
                .andExpect(jsonPath("$.annualInterestRate").value(0.4499))
                .andExpect(jsonPath("$.nextDueDate").value("2026-05-20"));
        mockMvc.perform(get("/api/applications/{reference}", reference).with(user(customer.getEmail())))
                .andExpect(jsonPath("$.loan.loanReference").value(loanReference));
        assertThat(accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow().getBalance())
                .isEqualByComparingTo("20000.00");

        AdminAuditEvent event = adminEvents().getFirst();
        assertThat(event.getEventType()).isEqualTo(AuditEventType.APPLICATION_APPROVED);
        assertThat(event.getTargetReference()).isEqualTo(reference);
        assertThat(event.getSubjectCustomer().getId()).isEqualTo(customer.getId());
        OutboxEvent decision = outboxEventRepository.findAll().stream()
                .filter(outboxEvent -> outboxEvent.getAggregateId().equals(reference))
                .findFirst().orElseThrow();
        assertThat(decision.getType()).isEqualTo(ApplicationApproved.TYPE);
        assertThat(objectMapper.readValue(decision.getPayload(), ApplicationApproved.class)).isEqualTo(new ApplicationApproved(
                reference, customer.getEmail(), ApplicationKind.LOAN, new BigDecimal("20000.00"), CurrencyCode.TRY));
    }

    @Test
    void aFrozenAccountDeclinesTheApplicationOnItsOwn() throws Exception {
        String reference = applyForLoan(account, IDEMPOTENCY_KEY);
        freezeAndSave(account.getLedgerAccount());

        approve(reference)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.declinedAutomatically").value(true))
                .andExpect(jsonPath("$.decidedBy").value("admin@neobank.test"))
                .andExpect(jsonPath("$.declineReason").value(
                        "The account " + account.getAccountNumber() + " is frozen, so the Loan can't be paid out or repaid."));

        assertThat(loanRepository.count()).isZero();
        AdminAuditEvent event = adminEvents().getFirst();
        assertThat(event.getEventType()).isEqualTo(AuditEventType.APPLICATION_DECLINED);
        assertThat(objectMapper.readTree(event.getDetails()).get("automatic").asBoolean()).isTrue();
        OutboxEvent decision = outboxEventRepository.findAll().stream()
                .filter(outboxEvent -> outboxEvent.getAggregateId().equals(reference))
                .findFirst().orElseThrow();
        assertThat(decision.getType()).isEqualTo(ApplicationDeclined.TYPE);
        assertThat(objectMapper.readValue(decision.getPayload(), ApplicationDeclined.class)).isEqualTo(new ApplicationDeclined(reference, customer.getEmail(), ApplicationKind.LOAN,
                "The account " + account.getAccountNumber() + " is frozen, so the Loan can't be paid out or repaid."));
    }

    @Test
    void aClosedRepaymentAccountDeclinesTheApplicationOnItsOwn() throws Exception {
        Account repaymentAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));
        String reference = applyForLoan(repaymentAccount, IDEMPOTENCY_KEY);
        transactionTemplate.executeWithoutResult(status ->
                accountRepository.findByAccountNumber(repaymentAccount.getAccountNumber()).orElseThrow()
                        .close(accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow(), mutableClock.instant()));

        approve(reference)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.declineReason").value(
                        "The account " + repaymentAccount.getAccountNumber() + " is closed, so the Loan can't be paid out or repaid."));

        assertThat(loanRepository.count()).isZero();
    }

    @Test
    void onlyAPendingApplicationCanBeApproved() throws Exception {
        String approved = applyForLoan(account, IDEMPOTENCY_KEY);
        approve(approved).andExpect(status().isOk());
        String expired = applyForLoan(account, "2".repeat(32));
        mutableClock.setInstant(SUBMITTED_AT.plus(Duration.ofDays(30)));

        approve(approved)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Application not pending"));
        approve(expired)
                .andExpect(status().isConflict());

        assertThat(loanRepository.count()).isOne();
    }

    @Test
    void anUnknownApplicationIsNotFound() throws Exception {
        approve("f".repeat(32))
                .andExpect(status().isNotFound());
    }

    @Test
    void aCustomerCannotApprove() throws Exception {
        String reference = applyForLoan(account, IDEMPOTENCY_KEY);

        mockMvc.perform(post("/api/admin/applications/{reference}/approve", reference).with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void anApprovalAndACancelAtTheSameTimeLeaveOneDecision() throws Exception {
        String reference = applyForLoan(account, IDEMPOTENCY_KEY);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Callable<Object>> decisions = List.of(
                () -> applicationService.approveApplication(ADMIN_PRINCIPAL, reference, null),
                () -> applicationService.cancelApplication(reference, customer.getEmail())
        );
        List<Future<?>> results = new ArrayList<>();

        try {
            for(Callable<Object> decision : decisions) {
                results.add(executor.submit(() -> {
                    start.await();
                    return decision.call();
                }));
            }

            start.countDown();

            int decided = 0;
            int rejected = 0;

            for(Future<?> result : results) {
                try {
                    result.get(20, TimeUnit.SECONDS);
                    decided++;
                } catch(ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(ApplicationNotPendingException.class);
                    rejected++;
                }
            }

            assertThat(decided).isOne();
            assertThat(rejected).isOne();
        } finally {
            executor.shutdownNow();
        }

        assertThat(loanRepository.count()).isLessThanOrEqualTo(1);
    }

    private String applyForLoan(Account repaymentAccount, String idempotencyKey) throws Exception {
        String body = mockMvc.perform(post("/api/loan-applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoanApplicationRequest(
                                new BigDecimal("20000.00"), 12, account.getAccountNumber(), repaymentAccount.getAccountNumber()
                        )))
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return objectMapper.readTree(body).get("applicationReference").asString();
    }

    private ResultActions approve(String reference) throws Exception {
        return mockMvc.perform(post("/api/admin/applications/{reference}/approve", reference).with(ADMIN).with(csrf()));
    }

    private List<AdminAuditEvent> adminEvents() {
        return auditEventRepository.findAll(Sort.by("id")).stream()
                .filter(AdminAuditEvent.class::isInstance)
                .map(AdminAuditEvent.class::cast)
                .toList();
    }
}
