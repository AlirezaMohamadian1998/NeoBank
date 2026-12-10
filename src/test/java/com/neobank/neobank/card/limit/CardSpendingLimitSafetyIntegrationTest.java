package com.neobank.neobank.card.limit;

import com.neobank.neobank.card.Card;
import com.neobank.neobank.card.debit.DebitCard;
import com.neobank.neobank.card.payment.CardPaymentService;
import com.neobank.neobank.card.payment.dto.CardPurchaseRequest;
import com.neobank.neobank.card.payment.dto.CardAuthorizationResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;

class CardSpendingLimitSafetyIntegrationTest extends CardIntegrationTestSupport {

    private static final String CARD_REFERENCE = "2".repeat(32);

    private static final String FIRST_KEY = "1".repeat(32);

    private static final String SECOND_KEY = "5".repeat(32);

    private static final long TIMEOUT_SECONDS = 20;

    @Autowired
    private CardPaymentService cardPaymentService;

    @MockitoSpyBean
    private IdempotencyService idempotencyService;

    @MockitoSpyBean
    private CardDailySpendService cardDailySpendService;

    @MockitoSpyBean
    private CardDailySpendRepository cardDailySpendRepositorySpy;

    private DebitCard debitCard;

    @BeforeEach
    void setUpCardWithSmallLimits() {
        account.getLedgerAccount().credit(new BigDecimal("1000.00"));
        ledgerAccountRepository.save(account.getLedgerAccount());

        LedgerAccount settlementLedger = LedgerAccount.createNew("9".repeat(32), LedgerAccountType.ASSET, CurrencyCode.TRY, BigDecimal.ZERO, null);
        settlementLedger.debit(new BigDecimal("10000.00"));
        internalAccountRepository.save(InternalAccount.createNew(InternalAccountPurpose.SETTLEMENT, settlementLedger));

        debitCard = savedActiveDebitCard(CARD_REFERENCE, CardSpendingLimits.createNew(new BigDecimal("100.00"), new BigDecimal("250.00")));
    }

    @Test
    void concurrentFirstPurchasesOfTheDayBothSucceedWithOneRow() throws Exception {
        AtomicInteger raceCount = countThrown(CardDailySpendRaceException.class);
        AtomicInteger attemptCount = gateSecondPurchaseBehindFirstCommit();

        PurchaseOutcome outcome = purchaseConcurrently("60.00", "70.00");

        assertThat(outcome.first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS).heldAmount()).isEqualByComparingTo("60.00");
        assertThat(outcome.second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS).heldAmount()).isEqualByComparingTo("70.00");

        assertThat(raceCount.get()).isOne();
        assertThat(attemptCount.get()).isEqualTo(3);

        assertThat(cardDailySpendRepository.count()).isOne();
        assertThat(spentToday()).isEqualByComparingTo("130.00");
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("870.00");
    }

    @Test
    void concurrentPurchasesCannotTogetherExceedDailyLimit() throws Exception {
        CardDailySpend todaysSpend = CardDailySpend.createNew(debitCard, LocalDate.now(clock));
        todaysSpend.add(new BigDecimal("100.00"), debitCard.getSpendingLimits());
        cardDailySpendRepository.save(todaysSpend);

        AtomicInteger conflictCount = countThrown(ConcurrencyFailureException.class);
        AtomicInteger attemptCount = gateSecondPurchaseBehindFirstCommit();

        PurchaseOutcome outcome = purchaseConcurrently("100.00", "100.00");

        assertThat(outcome.first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS).heldAmount()).isEqualByComparingTo("100.00");

        assertThatThrownBy(() -> outcome.second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(CardLimitExceededException.class);

        assertThat(conflictCount.get()).isOne();
        assertThat(attemptCount.get()).isEqualTo(3);

        assertThat(spentToday()).isEqualByComparingTo("200.00");
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("900.00");
        assertThat(bankTransactionRepository.count()).isOne();
    }

    private AtomicInteger gateSecondPurchaseBehindFirstCommit() {
        IdempotencyService idempotencySpy = AopTestUtils.getUltimateTargetObject(idempotencyService);

        CountDownLatch bothRead = new CountDownLatch(2);
        AtomicInteger attemptCount = new AtomicInteger();
        ThreadLocal<String> currentKey = new ThreadLocal<>();

        doAnswer(invocation -> {
            currentKey.set(invocation.getArgument(0));
            attemptCount.getAndIncrement();
            return invocation.callRealMethod();
        }).when(idempotencySpy).findAndValidateRecord(anyString(), anyString(), anyString());

        var defaultAnswer = mockingDetails(cardDailySpendRepositorySpy).getMockCreationSettings().getDefaultAnswer();

        doAnswer(invocation -> {
            Object result = defaultAnswer.answer(invocation);

            if (bothRead.getCount() > 0) {
                bothRead.countDown();
                assertThat(bothRead.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                        .as("Both purchases should read daily spend before either commits")
                        .isTrue();

                if (SECOND_KEY.equals(currentKey.get())) {
                    assertThat(firstCommitted.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                            .as("The first purchase should commit before the second continues")
                            .isTrue();
                }
            }

            return result;
        }).when(cardDailySpendRepositorySpy).findByCardAndSpendDate(any(Card.class), any(LocalDate.class));

        return attemptCount;
    }

    private AtomicInteger countThrown(Class<? extends Throwable> type) {
        CardDailySpendService spy = AopTestUtils.getUltimateTargetObject(cardDailySpendService);
        AtomicInteger count = new AtomicInteger();

        doAnswer(invocation -> {
            try {
                return invocation.callRealMethod();
            } catch (Throwable thrown) {
                if (type.isInstance(thrown)) {
                    count.incrementAndGet();
                }
                throw thrown;
            }
        }).when(spy).recordSpend(any(Card.class), any(LocalDate.class), any(BigDecimal.class));

        return count;
    }

    private final CountDownLatch firstCommitted = new CountDownLatch(1);

    private PurchaseOutcome purchaseConcurrently(String firstAmount, String secondAmount) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<CardAuthorizationResponse> first = executor.submit(() -> purchase(firstAmount, FIRST_KEY));
            Future<CardAuthorizationResponse> second = executor.submit(() -> purchase(secondAmount, SECOND_KEY));

            try {
                first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } finally {
                firstCommitted.countDown();
            }

            try {
                second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (ExecutionException ignored) {
            }

            return new PurchaseOutcome(first, second);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private CardAuthorizationResponse purchase(String amount, String idempotencyKey) {
        return cardPaymentService.authorizePayment(
                CARD_REFERENCE,
                new CardPurchaseRequest(null, CurrencyCode.TRY, new BigDecimal(amount), null, "Test merchant"),
                idempotencyKey,
                customer.getEmail()
        );
    }

    private BigDecimal spentToday() {
        return cardDailySpendRepository.findByCardAndSpendDate(debitCard, LocalDate.now(clock))
                .orElseThrow()
                .getAmountSpent();
    }

    private record PurchaseOutcome(Future<CardAuthorizationResponse> first, Future<CardAuthorizationResponse> second) {
    }
}
