package com.neobank.neobank.application;

import com.neobank.neobank.audit.AuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.card.credit.CreditCardService;
import com.neobank.neobank.card.credit.dto.CreditCardApplicationRequest;
import com.neobank.neobank.card.credit.dto.CreditLimitIncreaseRequest;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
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
class CreditApplicationSubmissionIntegrationTest extends CardIntegrationTestSupport {

    private static final Instant NOW = Instant.parse("2026-04-15T10:00:00Z");

    private static final String KEY = "a".repeat(32);

    private static final String OTHER_KEY = "b".repeat(32);

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private CreditCardService creditCardService;

    @BeforeEach
    void fixNow() {
        mutableClock.setInstant(NOW);
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void applyingForACreditCardCreatesAPendingApplicationAtTheCurrencysRateAndOpensNothing() throws Exception {
        String reference = referenceOf(applyForCreditCard(CurrencyCode.TRY, KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("CREDIT_CARD"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.expiresAt").value("2026-05-15T10:00:00Z"))
                .andExpect(jsonPath("$.creditCard.currency").value("TRY"))
                .andExpect(jsonPath("$.creditCard.annualInterestRate").value(0.5100))
                .andExpect(jsonPath("$.creditCard.cardReference").doesNotExist())
                .andExpect(jsonPath("$.loan").doesNotExist())
                .andExpect(jsonPath("$.creditLimitIncrease").doesNotExist()));

        assertThat(creditAccountRepository.count()).isZero();
        assertThat(creditCardRepository.count()).isZero();
        assertThat(auditEventRepository.findAll())
                .extracting(AuditEvent::getEventType, AuditEvent::getTargetReference)
                .containsExactly(tuple(AuditEventType.APPLICATION_SUBMITTED, reference));
    }

    @Test
    void aSecondCreditCardApplicationIsRejectedWhileOneIsPending() throws Exception {
        applyForCreditCard(CurrencyCode.TRY, KEY).andExpect(status().isCreated());

        applyForCreditCard(CurrencyCode.USD, OTHER_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Application already pending"));
    }

    @Test
    void anExpiredCreditCardApplicationDoesNotBlockANewOne() throws Exception {
        applyForCreditCard(CurrencyCode.TRY, KEY).andExpect(status().isCreated());
        mutableClock.setInstant(NOW.plus(Duration.ofDays(30)));

        applyForCreditCard(CurrencyCode.TRY, OTHER_KEY).andExpect(status().isCreated());
    }

    @Test
    void applyingTwiceWithTheSameKeyCreatesOneApplication() throws Exception {
        String first = referenceOf(applyForCreditCard(CurrencyCode.TRY, KEY));

        applyForCreditCard(CurrencyCode.TRY, KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.applicationReference").value(first));

        assertThat(applicationRepository.count()).isOne();
    }

    @Test
    void applyingForAHigherLimitCreatesAPendingIncreaseAndLeavesTheLimit() throws Exception {
        String cardReference = issueCreditCard(CurrencyCode.TRY, "1".repeat(32)).cardReference();

        String reference = referenceOf(applyForIncrease(cardReference, "200000.00", KEY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("CREDIT_LIMIT_INCREASE"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.creditLimitIncrease.creditAccountNumber").value(creditAccountNumberOf(cardReference)))
                .andExpect(jsonPath("$.creditLimitIncrease.currency").value("TRY"))
                .andExpect(jsonPath("$.creditLimitIncrease.requestedCreditLimit").value(200000.00))
                .andExpect(jsonPath("$.creditLimitIncrease.approvedCreditLimit").doesNotExist())
                .andExpect(jsonPath("$.creditCard").doesNotExist()));

        BigDecimal creditLimit = transactionTemplate.execute(status -> creditAccountRepository.findAll().getFirst().getCreditLimit());
        assertThat(creditLimit).isEqualByComparingTo("150000.00");
        assertThat(auditEventRepository.findAll())
                .filteredOn(event -> event.getEventType() == AuditEventType.APPLICATION_SUBMITTED)
                .extracting(AuditEvent::getTargetReference)
                .contains(reference);
    }

    @ParameterizedTest
    @ValueSource(strings = {"150000.00", "100.00"})
    void aRequestedLimitNotAboveTheCurrentOneIsRejected(String requestedCreditLimit) throws Exception {
        String cardReference = issueCreditCard(CurrencyCode.TRY, "1".repeat(32)).cardReference();

        applyForIncrease(cardReference, requestedCreditLimit, KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid credit limit increase"));

        assertThat(increaseCount()).isZero();
    }

    @Test
    void aSecondIncreaseIsRejectedOnlyForTheSameCreditAccount() throws Exception {
        String firstCard = issueCreditCard(CurrencyCode.TRY, "1".repeat(32)).cardReference();
        String secondCard = issueCreditCard(CurrencyCode.USD, "2".repeat(32)).cardReference();
        applyForIncrease(firstCard, "200000.00", KEY).andExpect(status().isCreated());

        applyForIncrease(firstCard, "250000.00", OTHER_KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Application already pending"));
        applyForIncrease(secondCard, "8000.00", "c".repeat(32))
                .andExpect(status().isCreated());
    }

    @Test
    void aClosedCreditAccountIsRejected() throws Exception {
        String cardReference = issueCreditCard(CurrencyCode.TRY, "1".repeat(32)).cardReference();
        transactionTemplate.executeWithoutResult(status ->
                creditAccountRepository.findAll().getFirst().close(accountRepository.findAll().getFirst(), clock.instant()));

        applyForIncrease(cardReference, "200000.00", KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Credit account closed"));

        assertThat(increaseCount()).isZero();
    }

    @Test
    void anotherCustomersCardIsNotFound() throws Exception {
        String cardReference = issueCreditCard(CurrencyCode.TRY, "1".repeat(32)).cardReference();

        mockMvc.perform(post("/api/credit-cards/{cardReference}/credit-limit-increases", cardReference)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreditLimitIncreaseRequest(new BigDecimal("200000.00"))))
                        .header("Idempotency-Key", KEY)
                        .with(user("other@example.com")).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void theListFiltersCreditApplicationsByKind() throws Exception {
        String cardReference = issueCreditCard(CurrencyCode.TRY, "1".repeat(32)).cardReference();
        String cardApplication = referenceOf(applyForCreditCard(CurrencyCode.USD, KEY));
        mutableClock.setInstant(NOW.plusSeconds(1));
        String increase = referenceOf(applyForIncrease(cardReference, "200000.00", OTHER_KEY));

        listApplications("status", "PENDING")
                .andExpect(jsonPath("$.content[*].applicationReference", contains(increase, cardApplication)));
        listApplications("kind", "CREDIT_CARD", "status", "PENDING")
                .andExpect(jsonPath("$.content[*].applicationReference", contains(cardApplication)));
        listApplications("kind", "CREDIT_LIMIT_INCREASE")
                .andExpect(jsonPath("$.content[*].applicationReference", contains(increase)));
    }

    @Test
    void parallelIncreasesOnOneCreditAccountLeaveOnlyOnePending() throws Exception {
        String cardReference = issueCreditCard(CurrencyCode.TRY, "1".repeat(32)).cardReference();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<?>> submissions = new ArrayList<>();

        try {
            for(String key : List.of(KEY, OTHER_KEY)) {
                submissions.add(executor.submit(() -> {
                    start.await();
                    return creditCardService.submitCreditLimitIncrease(
                            cardReference, new CreditLimitIncreaseRequest(new BigDecimal("200000.00")), customer.getEmail(), key
                    );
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

        assertThat(increaseCount()).isOne();
    }

    private ResultActions applyForCreditCard(CurrencyCode currency, String idempotencyKey) throws Exception {
        return mockMvc.perform(post("/api/credit-card-applications")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new CreditCardApplicationRequest(currency)))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(customer.getEmail())).with(csrf()));
    }

    private ResultActions applyForIncrease(String cardReference, String requestedCreditLimit, String idempotencyKey) throws Exception {
        return mockMvc.perform(post("/api/credit-cards/{cardReference}/credit-limit-increases", cardReference)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new CreditLimitIncreaseRequest(new BigDecimal(requestedCreditLimit))))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(customer.getEmail())).with(csrf()));
    }

    private ResultActions listApplications(String... params) throws Exception {
        var request = get("/api/applications").with(user(customer.getEmail()));

        for(int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }

        return mockMvc.perform(request);
    }

    // Issuing a card in a test approves a Credit Card Application, so only the increases are counted
    private long increaseCount() {
        return applicationRepository.findAll().stream().filter(CreditLimitIncrease.class::isInstance).count();
    }

    private String creditAccountNumberOf(String cardReference) {
        return transactionTemplate.execute(status ->
                creditCardRepository.findByCardReference(cardReference).orElseThrow().getCreditAccount().getAccountNumber());
    }

    private String referenceOf(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString()).get("applicationReference").asString();
    }
}
