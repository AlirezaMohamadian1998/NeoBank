package com.neobank.neobank.card.payment;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.card.debit.DebitCard;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.ledger.InsufficientFundsException;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.CurrencyContext;
import com.neobank.neobank.transaction.FxInfo;
import com.neobank.neobank.transaction.FxRate;
import com.neobank.neobank.transaction.TransactionStatus;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CardAuthorizationTest {

    private static final Instant NOW = Instant.parse("2026-03-01T10:00:00Z");

    private static final Instant EXPIRES_AT = Instant.parse("2026-03-08T10:00:00Z");

    private Account fundingAccount;

    private DebitCard card;

    private LedgerAccount merchantLedger;

    @BeforeEach
    void setUp() {
        fundingAccount = TestFixtures.currentAccount(
                "12345678901234", "a".repeat(32), TestFixtures.customer("ada@example.com"), CurrencyCode.TRY);
        fundingAccount.getLedgerAccount().credit(new BigDecimal("100.00"));

        card = DebitCard.createNew(
                "c".repeat(32), "1234", YearMonth.of(2030, 1), YearMonth.of(2026, 3), fundingAccount, TestCardLimits.generous());

        merchantLedger = LedgerAccount.createNew("b".repeat(32), LedgerAccountType.LIABILITY, CurrencyCode.TRY, BigDecimal.ZERO, null);
    }

    @Test
    void createNewHoldsTheAmountOnTheFundingAccount() {
        CardAuthorization authorization = authorize("80.00");

        assertThat(authorization.getStatus()).isEqualTo(CardAuthorizationStatus.AUTHORIZED);
        assertThat(authorization.getHeldAmount()).isEqualByComparingTo("80.00");
        assertThat(fundingAccount.getBalance()).isEqualByComparingTo("100.00");
        assertThat(fundingAccount.getAvailableBalance()).isEqualByComparingTo("20.00");
    }

    @Test
    void authorizingMoreThanTheAvailableBalanceIsInsufficientFunds() {
        authorize("80.00");

        assertThatThrownBy(() -> authorize("20.01"))
                .isInstanceOf(InsufficientFundsException.class);

        assertThat(fundingAccount.getAvailableBalance()).isEqualByComparingTo("20.00");
    }

    @Test
    void createNewRejectsABlankMerchantName() {
        assertThatThrownBy(() -> CardAuthorization.createNew(
                "d".repeat(32), card, merchantLedger, " ", null,
                new BigDecimal("10.00"), CurrencyCode.TRY, null, EXPIRES_AT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Merchant name must not be blank or exceed 128 characters");

        assertThat(fundingAccount.getAvailableBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void partialCaptureLinksThePurchaseAndLeavesTheHoldForThePosting() {
        CardAuthorization authorization = authorize("80.00");
        BankTransaction purchase = purchase("60.00", CurrencyCode.TRY);

        authorization.capture(purchase, NOW);

        assertThat(authorization.getStatus()).isEqualTo(CardAuthorizationStatus.CAPTURED);
        assertThat(authorization.getPurchaseTransaction()).isSameAs(purchase);
        assertThat(fundingAccount.getLedgerAccount().getHeldAmount()).isEqualByComparingTo("80.00");
    }

    @Test
    void theFullAuthorizedAmountCanBeCapturedJustBeforeExpiry() {
        CardAuthorization authorization = authorize("80.00");

        authorization.capture(purchase("80.00", CurrencyCode.TRY), EXPIRES_AT.minusMillis(1));

        assertThat(authorization.getStatus()).isEqualTo(CardAuthorizationStatus.CAPTURED);
    }

    @Test
    void capturingMoreThanTheAuthorizedAmountIsRejected() {
        CardAuthorization authorization = authorize("80.00");

        assertThatThrownBy(() -> authorization.capture(purchase("80.01", CurrencyCode.TRY), NOW))
                .isInstanceOf(InvalidCardCaptureException.class)
                .hasMessage("Captured amount exceeds the authorized amount of 80.00");

        assertThat(authorization.getStatus()).isEqualTo(CardAuthorizationStatus.AUTHORIZED);
        assertThat(fundingAccount.getAvailableBalance()).isEqualByComparingTo("20.00");
    }

    @Test
    void captureAtTheExpiryTimeIsRejectedEvenBeforeTheJobRuns() {
        CardAuthorization authorization = authorize("80.00");

        assertThatThrownBy(() -> authorization.capture(purchase("80.00", CurrencyCode.TRY), EXPIRES_AT))
                .isInstanceOf(InvalidCardAuthorizationStatusException.class)
                .hasMessage("Card authorization has expired");

        assertThat(fundingAccount.getAvailableBalance()).isEqualByComparingTo("20.00");
    }

    @Test
    void captureRejectsAPurchaseInAnotherCurrency() {
        CardAuthorization authorization = authorize("80.00");

        assertThatThrownBy(() -> authorization.capture(purchase("80.00", CurrencyCode.USD), NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void capturedAuthorizationCannotBeCapturedReleasedOrExpired() {
        CardAuthorization authorization = authorize("80.00");
        authorization.capture(purchase("60.00", CurrencyCode.TRY), NOW);

        assertThatThrownBy(() -> authorization.capture(purchase("10.00", CurrencyCode.TRY), NOW))
                .isInstanceOf(InvalidCardAuthorizationStatusException.class)
                .hasMessage("Card authorization is captured");

        assertThatThrownBy(authorization::release)
                .isInstanceOf(InvalidCardAuthorizationStatusException.class);

        assertThatThrownBy(() -> authorization.expire(EXPIRES_AT))
                .isInstanceOf(InvalidCardAuthorizationStatusException.class);
    }

    @Test
    void releaseGivesTheHoldBack() {
        CardAuthorization authorization = authorize("80.00");

        authorization.release();

        assertThat(authorization.getStatus()).isEqualTo(CardAuthorizationStatus.RELEASED);
        assertThat(fundingAccount.getAvailableBalance()).isEqualByComparingTo("100.00");

        assertThatThrownBy(authorization::release)
                .isInstanceOf(InvalidCardAuthorizationStatusException.class)
                .hasMessage("Card authorization is released");
    }

    @Test
    void expireGivesTheHoldBackOnceTheExpiryTimeIsReached() {
        CardAuthorization authorization = authorize("80.00");

        assertThatThrownBy(() -> authorization.expire(EXPIRES_AT.minusMillis(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Card authorization has not expired yet");

        authorization.expire(EXPIRES_AT);

        assertThat(authorization.getStatus()).isEqualTo(CardAuthorizationStatus.EXPIRED);
        assertThat(fundingAccount.getAvailableBalance()).isEqualByComparingTo("100.00");

        assertThatThrownBy(() -> authorization.capture(purchase("80.00", CurrencyCode.TRY), NOW))
                .isInstanceOf(InvalidCardAuthorizationStatusException.class)
                .hasMessage("Card authorization is expired");
    }

    @Test
    void crossCurrencyAuthorizationHoldsTheConvertedAmount() {
        fundingAccount.getLedgerAccount().credit(new BigDecimal("9900.00"));

        CardAuthorization authorization = CardAuthorization.createNew(
                "d".repeat(32), card, merchantLedger, "Book Shop", null,
                new BigDecimal("100.00"), CurrencyCode.USD, usdToTryRates("34.12345678"), EXPIRES_AT);

        assertThat(authorization.getHeldAmount()).isEqualByComparingTo("3412.35");
        assertThat(fundingAccount.getAvailableBalance()).isEqualByComparingTo("6587.65");

        authorization.release();

        assertThat(fundingAccount.getAvailableBalance()).isEqualByComparingTo("10000.00");
    }

    @Test
    void authorizationInAnotherCurrencyWithoutRatesIsRejected() {
        assertThatThrownBy(() -> CardAuthorization.createNew(
                "d".repeat(32), card, merchantLedger, "Book Shop", null,
                new BigDecimal("10.00"), CurrencyCode.USD, null, EXPIRES_AT))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(fundingAccount.getAvailableBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void purchaseIsNotRefundedBeforeCaptureOrWhileTheCapturedPurchaseStands() {
        CardAuthorization authorization = authorize("80.00");

        assertThat(authorization.isPurchaseRefunded()).isFalse();

        authorization.capture(purchase("80.00", CurrencyCode.TRY), NOW);

        assertThat(authorization.isPurchaseRefunded()).isFalse();
    }

    @Test
    void purchaseIsRefundedOnceItsTransactionIsRefundedWhileTheAuthorizationStaysCaptured() {
        CardAuthorization authorization = authorize("80.00");
        BankTransaction purchase = purchase("80.00", CurrencyCode.TRY);
        authorization.capture(purchase, NOW);

        ReflectionTestUtils.setField(purchase, "status", TransactionStatus.REFUNDED);

        assertThat(authorization.isPurchaseRefunded()).isTrue();
        assertThat(authorization.getStatus()).isEqualTo(CardAuthorizationStatus.CAPTURED);
    }

    private FxInfo usdToTryRates(String tryPerUsd) {
        return FxInfo.createNew(null, Set.of(
                FxRate.createNew(CurrencyContext.REQUEST, CurrencyCode.USD, BigDecimal.ONE),
                FxRate.createNew(CurrencyContext.DESTINATION, CurrencyCode.TRY, new BigDecimal(tryPerUsd)),
                FxRate.createNew(CurrencyContext.SOURCE, CurrencyCode.TRY, new BigDecimal(tryPerUsd))
        ));
    }

    private CardAuthorization authorize(String amount) {
        return CardAuthorization.createNew(
                "d".repeat(32), card, merchantLedger, "Coffee Shop", null,
                new BigDecimal(amount), CurrencyCode.TRY, null, EXPIRES_AT);
    }

    private BankTransaction purchase(String amount, CurrencyCode currency) {
        return BankTransaction.createNew(new BigDecimal(amount), currency, TransactionType.CARD_PURCHASE, "e".repeat(32), null);
    }
}
