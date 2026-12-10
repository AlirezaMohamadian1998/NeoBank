package com.neobank.neobank.card.payment;

import com.neobank.neobank.card.payment.dto.CardPurchaseRequest;
import com.neobank.neobank.card.payment.dto.CardRefundResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.SimulatedFailureException;
import com.neobank.neobank.transaction.TransactionStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

class CardRefundSafetyIntegrationTest extends CardIntegrationTestSupport {

    private static final String CARD_REFERENCE = "2".repeat(32);
    private static final String MERCHANT_EMAIL = "merchant@example.com";
    private static final String MERCHANT_ACCOUNT_NUMBER = "98".repeat(7);
    private static final long TIMEOUT_SECONDS = 20;

    @Autowired
    private CardPaymentService cardPaymentService;

    @Autowired
    private CardAuthorizationService cardAuthorizationService;

    @Autowired
    private CardRefundService cardRefundService;

    @Autowired
    private PostgreSQLContainer postgres;

    @MockitoSpyBean
    private IdempotencyService idempotencyService;

    private String purchaseReference;

    @BeforeEach
    void setUpCardRefundSafetyFixture() {
        account.getLedgerAccount().credit(new BigDecimal("1000.00"));
        ledgerAccountRepository.save(account.getLedgerAccount());

        savedActiveDebitCard(CARD_REFERENCE, TestCardLimits.generous());

        savedMerchantAccount(MERCHANT_EMAIL, MERCHANT_ACCOUNT_NUMBER, "5".repeat(32), CurrencyCode.TRY);

        String authorizationReference = cardPaymentService.authorizePayment(
                CARD_REFERENCE,
                new CardPurchaseRequest(MERCHANT_ACCOUNT_NUMBER, CurrencyCode.TRY, new BigDecimal("250.00"), null, "Test merchant"),
                "c".repeat(32),
                customer.getEmail()
        ).authorizationReference();

        purchaseReference = cardAuthorizationService.captureForMerchant(
                MERCHANT_ACCOUNT_NUMBER, authorizationReference, new BigDecimal("250.00"), "d".repeat(32), MERCHANT_EMAIL
        ).purchaseReference();
    }

    @Test
    void concurrentRefundsWithDifferentKeysRefundExactlyOnce() throws Exception {
        int requests = 4;

        holdFirstRefundUntilOthersWaitOnLock(requests - 1);

        List<Future<CardRefundResponse>> futures = submitConcurrently(requests, i -> "%032x".formatted(i + 10));

        int succeeded = 0;
        List<Throwable> failures = new ArrayList<>();

        for(Future<CardRefundResponse> future : futures) {
            try {
                future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                succeeded++;
            } catch (ExecutionException e) {
                failures.add(e.getCause());
            }
        }

        assertThat(succeeded)
                .isOne();

        assertThat(failures)
                .hasSize(requests - 1)
                .allSatisfy(failure -> assertThat(failure)
                        .isInstanceOf(CardPurchaseNotRefundableException.class)
                        .hasMessage("Card purchase is already refunded"));

        assertRefundedExactlyOnce();
    }

    @Test
    void concurrentRefundsWithSameKeyReplayTheWinningRefund() throws Exception {
        holdFirstRefundUntilOthersWaitOnLock(1);

        List<Future<CardRefundResponse>> futures = submitConcurrently(2, i -> "a".repeat(32));

        CardRefundResponse first = futures.get(0).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        CardRefundResponse second = futures.get(1).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

        assertThat(second.refundReference())
                .as("the request that waited on the lock must replay the stored result, not get a 409")
                .isEqualTo(first.refundReference());

        assertThat(second.debitedAmount())
                .isEqualByComparingTo(first.debitedAmount());

        assertThat(second.balanceAfter())
                .isEqualByComparingTo(first.balanceAfter());

        assertRefundedExactlyOnce();
    }

    @Test
    void failedRefundRollsBackEverythingAndLeavesPurchaseRefundable() {
        IdempotencyService idempotencyServiceSpy = AopTestUtils.getUltimateTargetObject(idempotencyService);

        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new SimulatedFailureException("Simulated failure after flush");
        }).when(idempotencyServiceSpy)
                .save(any(IdempotencyRecord.class));

        assertThatThrownBy(() -> cardRefundService.refundPurchase(
                MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL
        ))
                .isInstanceOf(SimulatedFailureException.class);

        assertThat(bankTransactionRepository.findByReference(purchaseReference).orElseThrow().getStatus())
                .isSameAs(TransactionStatus.COMPLETED);

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("750.00");

        assertThat(balanceOf(MERCHANT_ACCOUNT_NUMBER))
                .isEqualByComparingTo("250.00");

        assertThat(cardRefundDetailsRepository.count())
                .isZero();

        assertThat(bankTransactionRepository.count())
                .isOne();

        assertThat(ledgerEntryRepository.count())
                .isEqualTo(2);

        assertThat(idempotencyRecordRepository.count())
                .as("only the authorization's and the capture's records")
                .isEqualTo(2);
    }

    /**
     * Makes the refund that holds the purchase lock pause just before it commits, until PostgreSQL reports
     * the given number of other transactions blocked on a row lock. This guarantees a real overlap
     * instead of requests that happen to run one after another.
     */
    private void holdFirstRefundUntilOthersWaitOnLock(int expectedWaiters) {
        IdempotencyService idempotencyServiceSpy = AopTestUtils.getUltimateTargetObject(idempotencyService);
        AtomicBoolean firstHolder = new AtomicBoolean(true);

        doAnswer(invocation -> {
            IdempotencyRecord record = invocation.getArgument(0);

            if(!record.getResultReference().equals(purchaseReference) && firstHolder.getAndSet(false)) {
                awaitLockWaiters(expectedWaiters);
            }

            return invocation.callRealMethod();
        }).when(idempotencyServiceSpy)
                .save(any(IdempotencyRecord.class));
    }

    /**
     * Polls PostgreSQL's lock table over a separate connection to confirm the expected number of
     * other transactions are blocked waiting on the purchase row lock.
     */
    private void awaitLockWaiters(int expectedWaiters) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(TIMEOUT_SECONDS));

        try (Connection connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             PreparedStatement statement = connection.prepareStatement(
                     "select count(*) from pg_locks where not granted"
             )) {

            while(Instant.now().isBefore(deadline)) {
                try (ResultSet resultSet = statement.executeQuery()) {
                    resultSet.next();

                    if(resultSet.getInt(1) >= expectedWaiters) {
                        return;
                    }
                }

                Thread.sleep(20);
            }
        }

        throw new IllegalStateException("Expected " + expectedWaiters + " transactions waiting on the purchase lock");
    }

    private List<Future<CardRefundResponse>> submitConcurrently(int requests, IntFunction<String> keyForRequest) throws InterruptedException {
        ExecutorService executor = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<CardRefundResponse>> futures = new ArrayList<>();

        for(int i = 0; i < requests; i++) {
            String idempotencyKey = keyForRequest.apply(i);

            futures.add(executor.submit(() -> {
                start.await();
                return cardRefundService.refundPurchase(MERCHANT_ACCOUNT_NUMBER, purchaseReference, idempotencyKey, MERCHANT_EMAIL);
            }));
        }

        start.countDown();
        executor.shutdown();

        assertThat(executor.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .as("all refund requests should finish within the timeout")
                .isTrue();

        return futures;
    }

    private void assertRefundedExactlyOnce() {
        assertThat(bankTransactionRepository.findByReference(purchaseReference).orElseThrow().getStatus())
                .isSameAs(TransactionStatus.REFUNDED);

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("1000.00");

        assertThat(balanceOf(MERCHANT_ACCOUNT_NUMBER))
                .isEqualByComparingTo("0.00");

        assertThat(cardRefundDetailsRepository.count())
                .isOne();

        assertThat(bankTransactionRepository.count())
                .isEqualTo(2);

        assertThat(ledgerEntryRepository.count())
                .isEqualTo(4);
    }

}
