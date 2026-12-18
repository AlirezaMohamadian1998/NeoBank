package com.neobank.neobank.card.credit;

import com.neobank.neobank.audit.AuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsUpdateRequest;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class CreditCardReplacementIntegrationTest extends CardIntegrationTestSupport {

    @Autowired
    private CreditCardService creditCardService;

    @Autowired
    private MutableClock mutableClock;

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void theReplacementIsANewInactiveCardOnTheSameCreditAccountWithTheBlockedCardsLimits() throws Exception {
        CreditCardRetrieveResponse blocked = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        mockMvc.perform(put("/api/credit-cards/{cardReference}/spending-limits", blocked.cardReference())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CardSpendingLimitsUpdateRequest(new BigDecimal("500.00"), new BigDecimal("2000.00"))))
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk());
        block(blocked.cardReference());

        String body = replace(blocked.cardReference(), "2".repeat(32))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.creditAccountNumber").value(blocked.creditAccountNumber()))
                .andExpect(jsonPath("$.spendingLimits.perTransactionLimit").value(500.00))
                .andExpect(jsonPath("$.spendingLimits.dailyLimit").value(2000.00))
                .andReturn().getResponse().getContentAsString();
        String replacement = objectMapper.readTree(body).get("cardReference").asString();

        assertThat(replacement).isNotEqualTo(blocked.cardReference());
        mockMvc.perform(get("/api/credit-cards/{cardReference}", blocked.cardReference()).with(user(customer.getEmail())))
                .andExpect(jsonPath("$.status").value("BLOCKED"));

        AuditEvent event = auditEventRepository.findAll(Sort.by("id")).getLast();
        assertThat(event.getEventType()).isEqualTo(AuditEventType.CARD_REPLACED);
        assertThat(event.getTargetType()).isEqualTo(AuditTargetType.CREDIT_CARD);
        assertThat(event.getTargetReference()).isEqualTo(blocked.cardReference());
        assertThat(objectMapper.readTree(event.getDetails()))
                .isEqualTo(objectMapper.readTree("{\"from\": \"" + blocked.cardReference() + "\", \"to\": \"" + replacement + "\"}"));
    }

    @Test
    void theReplacementSpendsFromTheSameCreditAccount() throws Exception {
        CreditCardRetrieveResponse blocked = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        purchase(blocked.cardReference(), account.getAccountNumber(), "1000.00", CurrencyCode.TRY, "2".repeat(32))
                .andExpect(status().isCreated());
        block(blocked.cardReference());
        String replacement = replacementOf(blocked.cardReference(), "3".repeat(32));
        activate(replacement);

        purchase(replacement, account.getAccountNumber(), "500.00", CurrencyCode.TRY, "4".repeat(32))
                .andExpect(status().isCreated());

        for(String cardReference : List.of(blocked.cardReference(), replacement)) {
            mockMvc.perform(get("/api/credit-cards/{cardReference}", cardReference).with(user(customer.getEmail())))
                    .andExpect(jsonPath("$.creditAccountNumber").value(blocked.creditAccountNumber()));
        }

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}", blocked.creditAccountNumber()).with(user(customer.getEmail())))
                .andExpect(jsonPath("$.availableCredit").value(148500.00));
    }

    @Test
    void replayingTheSameKeyReturnsTheSameReplacement() throws Exception {
        CreditCardRetrieveResponse blocked = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        block(blocked.cardReference());

        String first = replacementOf(blocked.cardReference(), "2".repeat(32));
        String replay = replacementOf(blocked.cardReference(), "2".repeat(32));

        assertThat(replay).isEqualTo(first);
        assertThat(cardRepository.count()).isEqualTo(2);
    }

    @Test
    void onlyABlockedCardCanBeReplaced() throws Exception {
        CreditCardRetrieveResponse active = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));

        replace(active.cardReference(), "2".repeat(32))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Credit card not replaceable"))
                .andExpect(jsonPath("$.detail").value("Only a blocked or closed credit card can be replaced"));

        assertThat(cardRepository.count()).isOne();
    }

    @Test
    void aClosedCardCanBeReplaced() throws Exception {
        CreditCardRetrieveResponse closed = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        changeStatus(closed.cardReference(), "CLOSED");

        replace(closed.cardReference(), "2".repeat(32))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.creditAccountNumber").value(closed.creditAccountNumber()));
        mockMvc.perform(get("/api/credit-cards/{cardReference}", closed.cardReference()).with(user(customer.getEmail())))
                .andExpect(jsonPath("$.status").value("CLOSED"));
    }

    @Test
    void anExpiredCardIsReplacedOnceClosed() throws Exception {
        mutableClock.setInstant(Instant.parse("2026-01-15T10:00:00Z"));
        CreditCardRetrieveResponse expired = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        mutableClock.setInstant(Instant.parse("2031-02-15T10:00:00Z"));
        changeStatus(expired.cardReference(), "CLOSED");

        replace(expired.cardReference(), "2".repeat(32))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.expirationYearMonth").value("2036-02"));
    }

    @Test
    void aBlockedCardIsReplacedOnlyOnce() throws Exception {
        CreditCardRetrieveResponse blocked = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        block(blocked.cardReference());
        replace(blocked.cardReference(), "2".repeat(32)).andExpect(status().isCreated());

        replace(blocked.cardReference(), "3".repeat(32))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("This credit account already has a card in use"));

        assertThat(cardRepository.count()).isEqualTo(2);
    }

    @Test
    void aBlockedReplacementCanBeReplacedAgain() throws Exception {
        CreditCardRetrieveResponse blocked = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        block(blocked.cardReference());
        String replacement = replacementOf(blocked.cardReference(), "2".repeat(32));
        block(replacement);

        replace(replacement, "3".repeat(32))
                .andExpect(status().isCreated());
    }

    @Test
    void aCardOfAClosedCreditAccountCannotBeReplaced() throws Exception {
        CreditCardRetrieveResponse blocked = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        block(blocked.cardReference());
        transactionTemplate.executeWithoutResult(status ->
                creditCardRepository.findByCardReference(blocked.cardReference()).orElseThrow().getCreditAccount()
                        .close(accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow(), clock.instant()));

        replace(blocked.cardReference(), "2".repeat(32))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Credit account closed"));
    }

    @Test
    void anotherCustomersCardIsNotFound() throws Exception {
        CreditCardRetrieveResponse blocked = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        block(blocked.cardReference());

        mockMvc.perform(post("/api/credit-cards/{cardReference}/replacement", blocked.cardReference())
                        .header("Idempotency-Key", "2".repeat(32))
                        .with(user("other@example.com")).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Credit card not found"));
    }

    @Test
    void replacingNeedsAnIdempotencyKey() throws Exception {
        CreditCardRetrieveResponse blocked = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        block(blocked.cardReference());

        mockMvc.perform(post("/api/credit-cards/{cardReference}/replacement", blocked.cardReference())
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void parallelReplacementsLeaveOneReplacement() throws Exception {
        CreditCardRetrieveResponse blocked = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        block(blocked.cardReference());
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<?>> results = new ArrayList<>();

        try {
            for(String key : List.of("2".repeat(32), "3".repeat(32))) {
                results.add(executor.submit(() -> {
                    start.await();
                    return creditCardService.replaceCreditCard(blocked.cardReference(), customer.getEmail(), key);
                }));
            }

            start.countDown();

            int rejected = 0;

            for(Future<?> result : results) {
                try {
                    result.get(20, TimeUnit.SECONDS);
                } catch(ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(CreditCardNotReplaceableException.class);
                    rejected++;
                }
            }

            assertThat(rejected).isOne();
        } finally {
            executor.shutdownNow();
        }

        assertThat(cardRepository.count()).isEqualTo(2);
    }

    private ResultActions replace(String cardReference, String idempotencyKey) throws Exception {
        return mockMvc.perform(post("/api/credit-cards/{cardReference}/replacement", cardReference)
                .header("Idempotency-Key", idempotencyKey)
                .with(user(customer.getEmail())).with(csrf()));
    }

    private String replacementOf(String cardReference, String idempotencyKey) throws Exception {
        String body = replace(cardReference, idempotencyKey)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return objectMapper.readTree(body).get("cardReference").asString();
    }

    private void block(String cardReference) throws Exception {
        changeStatus(cardReference, "BLOCKED");
    }

    private void activate(String cardReference) throws Exception {
        changeStatus(cardReference, "ACTIVE");
    }

    private void changeStatus(String cardReference, String status) throws Exception {
        mockMvc.perform(patch("/api/credit-cards/{cardReference}/status/{status}", cardReference, status)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk());
    }
}
