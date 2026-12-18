package com.neobank.neobank.application;

import com.neobank.neobank.audit.AuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class ApplicationCancellingIntegrationTest extends TransactionApiIntegrationTestSupport {

    private static final Instant NOW = Instant.parse("2026-04-15T10:00:00Z");

    @Autowired
    private MutableClock mutableClock;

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
    void cancellingAPendingApplicationMarksItCancelled() throws Exception {
        String reference = applyForLoan(IDEMPOTENCY_KEY);
        mutableClock.setInstant(NOW.plus(Duration.ofHours(1)));

        cancel(reference)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.decidedAt").value("2026-04-15T11:00:00Z"))
                .andExpect(jsonPath("$.declineReason").doesNotExist());

        assertThat(auditEventRepository.findAll())
                .extracting(AuditEvent::getEventType, AuditEvent::getTargetReference)
                .containsExactly(
                        tuple(AuditEventType.APPLICATION_SUBMITTED, reference),
                        tuple(AuditEventType.APPLICATION_CANCELLED, reference)
                );
    }

    @Test
    void aCancelledApplicationDoesNotBlockANewOne() throws Exception {
        cancel(applyForLoan(IDEMPOTENCY_KEY)).andExpect(status().isOk());

        applyForLoan("2".repeat(32));

        assertThat(applicationRepository.count()).isEqualTo(2);
    }

    @Test
    void cancellingTwiceIsRejected() throws Exception {
        String reference = applyForLoan(IDEMPOTENCY_KEY);
        cancel(reference).andExpect(status().isOk());

        cancel(reference)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Application not pending"));
    }

    @Test
    void anExpiredApplicationCannotBeCancelled() throws Exception {
        String reference = applyForLoan(IDEMPOTENCY_KEY);
        mutableClock.setInstant(NOW.plus(Duration.ofDays(30)));

        cancel(reference)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Application not pending"));
    }

    @Test
    void anotherCustomersApplicationIsNotFound() throws Exception {
        String reference = applyForLoan(IDEMPOTENCY_KEY);

        mockMvc.perform(post("/api/applications/{reference}/cancel", reference).with(user("other@example.com")).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Application not found"));
    }

    @Test
    void aMalformedReferenceIsRejected() throws Exception {
        cancel("not-a-reference")
                .andExpect(status().isBadRequest());
    }

    @Test
    void parallelCancelsCancelOnce() throws Exception {
        String reference = applyForLoan(IDEMPOTENCY_KEY);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<?>> cancels = new ArrayList<>();

        try {
            for(int i = 0; i < 2; i++) {
                cancels.add(executor.submit(() -> {
                    start.await();
                    return applicationService.cancelApplication(reference, customer.getEmail());
                }));
            }

            start.countDown();

            int cancelled = 0;
            int rejected = 0;

            for(Future<?> cancel : cancels) {
                try {
                    cancel.get(20, TimeUnit.SECONDS);
                    cancelled++;
                } catch(ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(ApplicationNotPendingException.class);
                    rejected++;
                }
            }

            assertThat(cancelled).isOne();
            assertThat(rejected).isOne();
        } finally {
            executor.shutdownNow();
        }

        assertThat(auditEventRepository.findAll())
                .filteredOn(event -> event.getEventType() == AuditEventType.APPLICATION_CANCELLED)
                .hasSize(1);
    }

    private String applyForLoan(String idempotencyKey) throws Exception {
        String body = mockMvc.perform(post("/api/loan-applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoanApplicationRequest(
                                new BigDecimal("20000.00"), 12, account.getAccountNumber(), account.getAccountNumber()
                        )))
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return objectMapper.readTree(body).get("applicationReference").asString();
    }

    private ResultActions cancel(String reference) throws Exception {
        return mockMvc.perform(post("/api/applications/{reference}/cancel", reference)
                .with(user(customer.getEmail())).with(csrf()));
    }
}
