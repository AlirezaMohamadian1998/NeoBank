package com.neobank.neobank.application;

import com.neobank.neobank.application.dto.ApplicationDeclineRequest;
import com.neobank.neobank.audit.AdminAuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.card.credit.dto.CreditCardApplicationRequest;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.outbox.OutboxEvent;
import com.neobank.neobank.outbox.OutboxEventRepository;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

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
class AdminApplicationDeclineIntegrationTest extends CardIntegrationTestSupport {

    private static final String ADMIN_PRINCIPAL = "admin:admin@neobank.test";

    private static final RequestPostProcessor ADMIN = user(ADMIN_PRINCIPAL).roles("ADMIN");

    private static final Instant NOW = Instant.parse("2026-04-15T10:00:00Z");

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ApplicationService applicationService;

    @BeforeEach
    void fixNow() {
        mutableClock.setInstant(NOW);
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void decliningRecordsTheReasonTheAdminAndTheDecision() throws Exception {
        String reference = applyForCreditCard("a".repeat(32));
        mutableClock.setInstant(NOW.plus(Duration.ofHours(2)));

        decline(reference, "  Your income is too low for this Credit Limit.  ")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.decidedAt").value("2026-04-15T12:00:00Z"))
                .andExpect(jsonPath("$.declineReason").value("Your income is too low for this Credit Limit."))
                .andExpect(jsonPath("$.decidedBy").value("admin@neobank.test"))
                .andExpect(jsonPath("$.declinedAutomatically").value(false));

        mockMvc.perform(get("/api/applications/{reference}", reference).with(user(customer.getEmail())))
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.declineReason").value("Your income is too low for this Credit Limit."))
                .andExpect(jsonPath("$.decidedBy").doesNotExist());

        AdminAuditEvent event = adminEvents().getFirst();
        assertThat(event.getEventType()).isEqualTo(AuditEventType.APPLICATION_DECLINED);
        assertThat(event.getTargetType()).isEqualTo(AuditTargetType.APPLICATION);
        assertThat(event.getTargetReference()).isEqualTo(reference);
        assertThat(event.getSubjectCustomer().getId()).isEqualTo(customer.getId());
        assertThat(objectMapper.readTree(event.getDetails())).isEqualTo(objectMapper.readTree(
                "{\"reason\": \"Your income is too low for this Credit Limit.\", \"automatic\": false}"));
        OutboxEvent decision = outboxEventRepository.findAll().stream()
                .filter(outboxEvent -> outboxEvent.getAggregateId().equals(reference))
                .findFirst().orElseThrow();
        assertThat(decision.getType()).isEqualTo(ApplicationDeclined.TYPE);
        assertThat(objectMapper.readValue(decision.getPayload(), ApplicationDeclined.class)).isEqualTo(new ApplicationDeclined(
                reference, customer.getEmail(), ApplicationKind.CREDIT_CARD, "Your income is too low for this Credit Limit."));
    }

    @Test
    void aDeclinedApplicationDoesNotBlockANewOne() throws Exception {
        decline(applyForCreditCard("a".repeat(32)), "Income too low").andExpect(status().isOk());

        applyForCreditCard("b".repeat(32));

        assertThat(applicationRepository.count()).isEqualTo(2);
    }

    @Test
    void onlyAPendingApplicationCanBeDeclined() throws Exception {
        String declined = applyForCreditCard("a".repeat(32));
        decline(declined, "Income too low").andExpect(status().isOk());
        String expired = applyForCreditCard("b".repeat(32));
        mutableClock.setInstant(NOW.plus(Duration.ofDays(30)));

        decline(declined, "Again")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Application not pending"));
        decline(expired, "Too late")
                .andExpect(status().isConflict());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 501})
    void aBlankOrTooLongReasonIsRejectedAndTheApplicationStaysPending(int length) throws Exception {
        String reference = applyForCreditCard("a".repeat(32));

        decline(reference, length == 0 ? "   " : "x".repeat(length))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/admin/applications/{reference}", reference).with(ADMIN))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void anUnknownApplicationIsNotFound() throws Exception {
        decline("f".repeat(32), "Income too low")
                .andExpect(status().isNotFound());
    }

    @Test
    void aCustomerCannotDecline() throws Exception {
        String reference = applyForCreditCard("a".repeat(32));

        mockMvc.perform(post("/api/admin/applications/{reference}/decline", reference)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ApplicationDeclineRequest("No")))
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void aDeclineAndACancelAtTheSameTimeLeaveOneDecision() throws Exception {
        String reference = applyForCreditCard("a".repeat(32));
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Callable<Object>> decisions = List.of(
                () -> applicationService.declineApplication(ADMIN_PRINCIPAL, reference, "Income too low"),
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
    }

    private String applyForCreditCard(String idempotencyKey) throws Exception {
        String body = mockMvc.perform(post("/api/credit-card-applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreditCardApplicationRequest(CurrencyCode.TRY)))
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return objectMapper.readTree(body).get("applicationReference").asString();
    }

    private ResultActions decline(String reference, String reason) throws Exception {
        return mockMvc.perform(post("/api/admin/applications/{reference}/decline", reference)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new ApplicationDeclineRequest(reason)))
                .with(ADMIN).with(csrf()));
    }

    private List<AdminAuditEvent> adminEvents() {
        return auditEventRepository.findAll(Sort.by("id")).stream()
                .filter(AdminAuditEvent.class::isInstance)
                .map(AdminAuditEvent.class::cast)
                .toList();
    }
}
