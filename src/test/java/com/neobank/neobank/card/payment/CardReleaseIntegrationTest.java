package com.neobank.neobank.card.payment;

import com.neobank.neobank.card.debit.DebitCard;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Import(MutableClockConfiguration.class)
class CardReleaseIntegrationTest extends CardIntegrationTestSupport {

    private static final String CARD_REFERENCE = "2".repeat(32);

    private static final String MERCHANT_ACCOUNT_NUMBER = "98".repeat(7);

    private static final String MERCHANT_EMAIL = "merchant@example.com";

    private static final Instant NOW = Instant.parse("2026-03-01T10:00:00Z");

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private CardAuthorizationService cardAuthorizationService;

    private DebitCard debitCard;

    private String authorizationReference;

    @BeforeEach
    void authorize() throws Exception {
        mutableClock.setInstant(NOW);

        account.getLedgerAccount().credit(new BigDecimal("1000.00"));
        ledgerAccountRepository.save(account.getLedgerAccount());

        debitCard = savedActiveDebitCard(CARD_REFERENCE, TestCardLimits.generous());
        savedMerchantAccount(MERCHANT_EMAIL, MERCHANT_ACCOUNT_NUMBER, "3".repeat(32), CurrencyCode.TRY);

        authorizationReference = authorizationOf(
                purchase(CARD_REFERENCE, MERCHANT_ACCOUNT_NUMBER, "800.00", CurrencyCode.TRY, "1".repeat(32))
        ).authorizationReference();
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void releaseGivesTheHeldMoneyBackButNotTheDailyLimit() throws Exception {
        release(MERCHANT_ACCOUNT_NUMBER, authorizationReference, MERCHANT_EMAIL)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.authorizationReference").value(authorizationReference))
                .andExpect(jsonPath("$.status").value("RELEASED"))
                .andExpect(jsonPath("$.merchantAccountNumber").value(MERCHANT_ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.amount").value(800.00))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.merchantName").value("Test merchant"))
                .andExpect(jsonPath("$.cardLastFourDigits").value(debitCard.getLastFourDigits()))
                .andExpect(jsonPath("$.authorizedAt").value(NOW.toString()))
                .andExpect(jsonPath("$.expiresAt").value("2026-03-08T10:00:00Z"))
                .andExpect(jsonPath("$.heldAmount").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.linkedAccountNumber").doesNotHaveJsonPath());

        assertThat(heldOnCardAccount()).isEqualByComparingTo("0.00");
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("1000.00");
        assertThat(balanceOf(MERCHANT_ACCOUNT_NUMBER)).isEqualByComparingTo("0.00");
        assertThat(bankTransactionRepository.count()).isZero();
        assertThat(cardDailySpendRepository.findByCardAndSpendDate(debitCard, LocalDate.of(2026, 3, 1)).orElseThrow().getAmountSpent())
                .isEqualByComparingTo("800.00");
    }

    @Test
    void releasingAgainReturnsTheSameResponse() throws Exception {
        String first = release(MERCHANT_ACCOUNT_NUMBER, authorizationReference, MERCHANT_EMAIL)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String again = release(MERCHANT_ACCOUNT_NUMBER, authorizationReference, MERCHANT_EMAIL)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(again).isEqualTo(first);
        assertThat(heldOnCardAccount()).isEqualByComparingTo("0.00");
    }

    @Test
    void capturedAuthorizationCannotBeReleased() throws Exception {
        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "500.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());

        release(MERCHANT_ACCOUNT_NUMBER, authorizationReference, MERCHANT_EMAIL)
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Invalid card authorization status"))
                .andExpect(jsonPath("$.detail").value("Card authorization is captured"));

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("500.00");
    }

    @Test
    void expiredAuthorizationCannotBeReleased() throws Exception {
        mutableClock.setInstant(Instant.parse("2026-03-08T10:00:00Z"));

        transactionTemplate.executeWithoutResult(status ->
                cardAuthorizationRepository.findAndLockByReference(authorizationReference).orElseThrow().expire(mutableClock.instant()));

        release(MERCHANT_ACCOUNT_NUMBER, authorizationReference, MERCHANT_EMAIL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Card authorization is expired"));
    }

    @Test
    void releasedAuthorizationCannotBeCaptured() throws Exception {
        release(MERCHANT_ACCOUNT_NUMBER, authorizationReference, MERCHANT_EMAIL)
                .andExpect(status().isOk());

        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "800.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Card authorization is released"));

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("1000.00");
    }

    @Test
    void captureAndReleaseAtTheSameTimeLetOnlyOneThrough() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<?>> calls;
        try {
            calls = List.of(
                    executor.submit(() -> {
                        start.await();
                        return cardAuthorizationService.captureForMerchant(
                                MERCHANT_ACCOUNT_NUMBER, authorizationReference, new BigDecimal("500.00"), "a".repeat(32), MERCHANT_EMAIL);
                    }),
                    executor.submit(() -> {
                        start.await();
                        return cardAuthorizationService.releaseForMerchant(MERCHANT_ACCOUNT_NUMBER, authorizationReference, MERCHANT_EMAIL);
                    })
            );
            start.countDown();
        } finally {
            executor.shutdown();
        }

        int succeeded = 0;
        for (Future<?> call : calls) {
            try {
                call.get(20, TimeUnit.SECONDS);
                succeeded++;
            } catch (ExecutionException e) {
                assertThat(e.getCause()).isInstanceOf(InvalidCardAuthorizationStatusException.class);
            }
        }

        assertThat(succeeded).isEqualTo(1);
        assertThat(heldOnCardAccount()).isEqualByComparingTo("0.00");
        CardAuthorizationStatus status = transactionTemplate.execute(transaction ->
                cardAuthorizationRepository.findAndLockByReference(authorizationReference).orElseThrow().getStatus());
        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo(status == CardAuthorizationStatus.CAPTURED ? "500.00" : "1000.00");
    }

    @Test
    void anotherMerchantCannotReleaseTheAuthorization() throws Exception {
        savedMerchantAccount("other@example.com", "76".repeat(7), "4".repeat(32), CurrencyCode.TRY);

        release("76".repeat(7), authorizationReference, "other@example.com")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Card authorization not found"));

        release(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "other@example.com")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Merchant's account not found"));

        assertThat(heldOnCardAccount()).isEqualByComparingTo("800.00");
    }

    @Test
    void unknownAuthorizationIsNotFound() throws Exception {
        release(MERCHANT_ACCOUNT_NUMBER, "f".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Card authorization not found"));
    }

    private ResultActions release(String merchantAccountNumber, String reference, String email) throws Exception {
        return mockMvc.perform(post("/api/accounts/{merchantAccountNumber}/card-authorizations/{authorizationReference}/release",
                        merchantAccountNumber, reference)
                .with(user(email)).with(csrf()));
    }

    private BigDecimal heldOnCardAccount() {
        return ledgerAccountRepository.findById(account.getLedgerAccount().getId()).orElseThrow().getHeldAmount();
    }
}
