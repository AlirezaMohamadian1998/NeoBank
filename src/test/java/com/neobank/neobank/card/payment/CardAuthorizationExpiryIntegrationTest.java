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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class CardAuthorizationExpiryIntegrationTest extends CardIntegrationTestSupport {

    private static final String CARD_REFERENCE = "2".repeat(32);

    private static final String MERCHANT_ACCOUNT_NUMBER = "98".repeat(7);

    private static final String MERCHANT_EMAIL = "merchant@example.com";

    private static final Instant EXPIRES_AT = Instant.parse("2026-03-08T10:00:00Z");

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private CardAuthorizationExpiryJob cardAuthorizationExpiryJob;

    @Autowired
    private CardAuthorizationService cardAuthorizationService;

    private DebitCard debitCard;

    private String authorizationReference;

    @BeforeEach
    void authorize() throws Exception {
        mutableClock.setInstant(Instant.parse("2026-03-01T10:00:00Z"));

        account.getLedgerAccount().credit(new BigDecimal("1000.00"));
        ledgerAccountRepository.save(account.getLedgerAccount());

        debitCard = savedActiveDebitCard(CARD_REFERENCE, TestCardLimits.generous());
        savedMerchantAccount(MERCHANT_EMAIL, MERCHANT_ACCOUNT_NUMBER, "3".repeat(32), CurrencyCode.TRY);

        authorizationReference = authorize("800.00", "1".repeat(32));
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void jobExpiresTheHoldAtItsExpiryTimeButKeepsTheDailySpend() {
        mutableClock.setInstant(EXPIRES_AT);

        cardAuthorizationExpiryJob.expireDueAuthorizations();

        assertThat(statusOf(authorizationReference)).isSameAs(CardAuthorizationStatus.EXPIRED);
        assertThat(heldOnCardAccount()).isEqualByComparingTo("0.00");
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("1000.00");
        assertThat(bankTransactionRepository.count()).isZero();
        assertThat(cardDailySpendRepository.findByCardAndSpendDate(debitCard, LocalDate.of(2026, 3, 1)).orElseThrow().getAmountSpent())
                .isEqualByComparingTo("800.00");
    }

    @Test
    void jobLeavesHoldsThatHaveNotExpiredYet() {
        mutableClock.setInstant(EXPIRES_AT.minusMillis(1));

        cardAuthorizationExpiryJob.expireDueAuthorizations();

        assertThat(statusOf(authorizationReference)).isSameAs(CardAuthorizationStatus.AUTHORIZED);
        assertThat(heldOnCardAccount()).isEqualByComparingTo("800.00");
    }

    @Test
    void jobLeavesCapturedAndReleasedAuthorizations() throws Exception {
        String released = authorize("100.00", "2".repeat(32));

        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "500.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());
        cardAuthorizationService.releaseForMerchant(MERCHANT_ACCOUNT_NUMBER, released, MERCHANT_EMAIL);

        mutableClock.setInstant(EXPIRES_AT);

        cardAuthorizationExpiryJob.expireDueAuthorizations();

        assertThat(statusOf(authorizationReference)).isSameAs(CardAuthorizationStatus.CAPTURED);
        assertThat(statusOf(released)).isSameAs(CardAuthorizationStatus.RELEASED);
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("500.00");
    }

    @Test
    void expiredHoldCannotBeCaptured() throws Exception {
        mutableClock.setInstant(EXPIRES_AT);
        cardAuthorizationExpiryJob.expireDueAuthorizations();

        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "800.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Card authorization is expired"));

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("1000.00");
    }

    private String authorize(String amount, String idempotencyKey) throws Exception {
        return authorizationOf(purchase(CARD_REFERENCE, MERCHANT_ACCOUNT_NUMBER, amount, CurrencyCode.TRY, idempotencyKey))
                .authorizationReference();
    }

    private CardAuthorizationStatus statusOf(String reference) {
        return cardAuthorizationRepository.findByReference(reference).orElseThrow().getStatus();
    }

    private BigDecimal heldOnCardAccount() {
        return ledgerAccountRepository.findById(account.getLedgerAccount().getId()).orElseThrow().getHeldAmount();
    }
}
