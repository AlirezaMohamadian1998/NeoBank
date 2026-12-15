package com.neobank.neobank.card.payment;

import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.payment.dto.CardAuthorizationResponse;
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

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Import(MutableClockConfiguration.class)
class CardCaptureIntegrationTest extends CardIntegrationTestSupport {

    private static final String CARD_REFERENCE = "2".repeat(32);

    private static final String MERCHANT_ACCOUNT_NUMBER = "98".repeat(7);

    private static final String MERCHANT_EMAIL = "merchant@example.com";

    @Autowired
    private MutableClock mutableClock;

    private String authorizationReference;

    @BeforeEach
    void authorize() throws Exception {
        mutableClock.setInstant(Instant.parse("2026-03-01T10:00:00Z"));

        account.getLedgerAccount().credit(new BigDecimal("1000.00"));
        ledgerAccountRepository.save(account.getLedgerAccount());

        savedActiveDebitCard(CARD_REFERENCE, TestCardLimits.generous());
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
    void partialCaptureMovesTheCapturedAmountAndFreesTheRest() throws Exception {
        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "600.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.authorizationReference").value(authorizationReference))
                .andExpect(jsonPath("$.purchaseReference").isNotEmpty())
                .andExpect(jsonPath("$.authorizedAmount").value(800.00))
                .andExpect(jsonPath("$.capturedAmount").value(600.00))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.creditedAmount").value(600.00))
                .andExpect(jsonPath("$.creditedCurrency").value("TRY"))
                .andExpect(jsonPath("$.balanceAfter").value(600.00))
                .andExpect(jsonPath("$.merchantName").value("Test merchant"))
                .andExpect(jsonPath("$.merchantAccountNumber").value(MERCHANT_ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.cardLastFourDigits").isNotEmpty())
                .andExpect(jsonPath("$.createdAt").isNotEmpty());

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("400.00");
        assertThat(heldOnCardAccount()).isEqualByComparingTo("0.00");
        assertThat(balanceOf(MERCHANT_ACCOUNT_NUMBER)).isEqualByComparingTo("600.00");
        assertThat(cardAuthorizationRepository.findByReference(authorizationReference).orElseThrow().getStatus())
                .isSameAs(CardAuthorizationStatus.CAPTURED);
        assertThat(cardPurchaseDetailsRepository.count()).isOne();
    }

    @Test
    void purchaseLinesAndDetailsShowWhenThePaymentWasAuthorized() throws Exception {
        mutableClock.setInstant(Instant.parse("2026-03-03T09:00:00Z"));

        String purchaseReference = objectMapper.readTree(
                capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "600.00", "a".repeat(32), MERCHANT_EMAIL)
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).get("purchaseReference").asString();

        for(String email : new String[]{customer.getEmail(), MERCHANT_EMAIL}) {
            mockMvc.perform(get("/api/transactions")
                            .param("type", "CARD_PURCHASE")
                            .with(user(email)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].createdAt").value("2026-03-03T09:00:00Z"))
                    .andExpect(jsonPath("$.content[0].authorizedAt").value("2026-03-01T10:00:00Z"));

            mockMvc.perform(get("/api/transactions/{transactionReference}", purchaseReference)
                            .with(user(email)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.authorizedAt").value("2026-03-01T10:00:00Z"));
        }
    }

    @Test
    void captureOverTheAuthorizedAmountIsRejected() throws Exception {
        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "800.01", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Invalid card capture"))
                .andExpect(jsonPath("$.detail").value("Captured amount exceeds the authorized amount of 800.00"));

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("1000.00");
        assertThat(heldOnCardAccount()).isEqualByComparingTo("800.00");
        assertThat(bankTransactionRepository.count()).isZero();
    }

    @Test
    void capturingTwiceWithSameIdempotencyKeyCapturesOnce() throws Exception {
        String first = capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "800.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String replay = capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "800.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat(replay).isEqualTo(first);
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("200.00");
        assertThat(bankTransactionRepository.count()).isOne();
    }

    @Test
    void capturedAuthorizationCannotBeCapturedAgain() throws Exception {
        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "300.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());

        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "300.00", "b".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Invalid card authorization status"))
                .andExpect(jsonPath("$.detail").value("Card authorization is captured"));

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("700.00");
        assertThat(bankTransactionRepository.count()).isOne();
    }

    @Test
    void captureAtTheExpiryTimeIsRejectedEvenBeforeTheAuthorizationIsExpired() throws Exception {
        mutableClock.setInstant(cardAuthorizationRepository.findByReference(authorizationReference).orElseThrow().getExpiresAt());

        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "800.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Card authorization has expired"));

        assertThat(heldOnCardAccount()).isEqualByComparingTo("800.00");
    }

    @Test
    void captureStillGoesThroughAfterTheCardIsBlocked() throws Exception {
        mockMvc.perform(patch("/api/debit-cards/{cardReference}/status/{status}", CARD_REFERENCE, CardStatus.BLOCKED.name())
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk());

        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "800.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("200.00");
    }

    @Test
    void captureStillGoesThroughAfterTheFundingAccountIsFrozen() throws Exception {
        freezeAndSave(account.getLedgerAccount());

        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "600.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("400.00");
        assertThat(balanceOf(MERCHANT_ACCOUNT_NUMBER)).isEqualByComparingTo("600.00");
        assertThat(heldOnCardAccount()).isEqualByComparingTo("0.00");
    }

    @Test
    void frozenFundingAccountRejectsANewPurchaseAndKeepsTheEarlierHold() throws Exception {
        freezeAndSave(account.getLedgerAccount());

        purchase(CARD_REFERENCE, MERCHANT_ACCOUNT_NUMBER, "100.00", CurrencyCode.TRY, "c".repeat(32))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"))
                .andExpect(jsonPath("$.detail").value("Account is frozen"));

        assertThat(heldOnCardAccount()).isEqualByComparingTo("800.00");
        assertThat(cardAuthorizationRepository.count()).isOne();
    }

    @Test
    void anotherMerchantCannotCaptureTheAuthorization() throws Exception {
        savedMerchantAccount("other@example.com", "76".repeat(7), "4".repeat(32), CurrencyCode.TRY);

        capture("76".repeat(7), authorizationReference, "800.00", "a".repeat(32), "other@example.com")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Card authorization not found"));

        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "800.00", "a".repeat(32), "other@example.com")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Merchant's account not found"));

        assertThat(heldOnCardAccount()).isEqualByComparingTo("800.00");
    }

    @Test
    void unknownAuthorizationIsNotFound() throws Exception {
        capture(MERCHANT_ACCOUNT_NUMBER, "f".repeat(32), "800.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Card authorization not found"));
    }

    @Test
    void captureWithoutAPositiveAmountIsRejected() throws Exception {
        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "0.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isBadRequest());

        assertThat(heldOnCardAccount()).isEqualByComparingTo("800.00");
    }

    @Test
    void captureWithMoreThanTwoDecimalsIsRejected() throws Exception {
        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "100.001", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.amount").value("Amount must be a valid decimal number"));

        assertThat(heldOnCardAccount()).isEqualByComparingTo("800.00");
    }

    @Test
    void heldMoneyCannotBeSpentByAnotherPayment() throws Exception {
        purchase(CARD_REFERENCE, MERCHANT_ACCOUNT_NUMBER, "300.00", CurrencyCode.TRY, "c".repeat(32))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Insufficient funds"));

        CardAuthorizationResponse second =
                authorizationOf(purchase(CARD_REFERENCE, MERCHANT_ACCOUNT_NUMBER, "200.00", CurrencyCode.TRY, "d".repeat(32)));

        assertThat(second.status()).isSameAs(CardAuthorizationStatus.AUTHORIZED);
        assertThat(heldOnCardAccount()).isEqualByComparingTo("1000.00");
    }

    @Test
    void holdLastsTheConfiguredDuration() {
        CardAuthorization authorization = cardAuthorizationRepository.findByReference(authorizationReference).orElseThrow();

        assertThat(authorization.getExpiresAt()).isEqualTo(authorization.getCreatedAt().plus(Duration.ofDays(7)));
    }

    private BigDecimal heldOnCardAccount() {
        return ledgerAccountRepository.findById(account.getLedgerAccount().getId()).orElseThrow().getHeldAmount();
    }
}
