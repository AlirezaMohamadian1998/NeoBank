package com.neobank.neobank.idempotency;

import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
// crons off: the cached context outlives this class and would run jobs during other tests
@TestPropertySource(properties = {
        "scheduling.enabled=true",
        "card-authorizations.cron=-",
        "credit-statements.cron=-",
        "loan-collections.cron=-",
        "savings-interest.cron=-",
        "idempotency.cleanup-cron=-"
})
class IdempotencyCleanupLockIntegrationTest extends TransactionApiIntegrationTestSupport {

    private static final String LOCK_KEY = "job-lock:default:idempotency-cleanup";

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private IdempotencyCleanupJob idempotencyCleanupJob;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @BeforeEach
    void storeAnExpiredRecord() throws Exception {
        redisTemplate.delete(redisTemplate.keys("job-lock:*"));

        Instant start = Instant.parse("2026-03-01T10:00:00Z");
        mutableClock.setInstant(start);
        deposit(account.getAccountNumber(), new DepositRequest(new BigDecimal("100.00"), "Deposit", CurrencyCode.TRY, null),
                IDEMPOTENCY_KEY, customer.getEmail())
                .andExpect(status().isCreated());
        mutableClock.setInstant(start.plusSeconds(24 * 3600 + 1));
    }

    @AfterEach
    void resetClockAndLocks() {
        mutableClock.reset();
        redisTemplate.delete(redisTemplate.keys("job-lock:*"));
    }

    @Test
    void cleanupIsSkippedWhileAnotherInstanceHoldsTheLock() {
        redisTemplate.opsForValue().set(LOCK_KEY, "other-instance", Duration.ofMinutes(1));

        idempotencyCleanupJob.deleteExpiredRecords();

        assertThat(expiredRecordExists()).isTrue();
    }

    @Test
    void cleanupRunsAndTakesTheLockWhenNoInstanceHoldsIt() {
        idempotencyCleanupJob.deleteExpiredRecords();

        assertThat(expiredRecordExists()).isFalse();
        assertThat(redisTemplate.hasKey(LOCK_KEY)).isTrue();
    }

    @Test
    void startupCatchUpRunsEvenWhileTheLockIsHeld() {
        redisTemplate.opsForValue().set(LOCK_KEY, "other-instance", Duration.ofMinutes(1));

        idempotencyCleanupJob.catchUpOnStartup();

        assertThat(expiredRecordExists()).isFalse();
    }

    private boolean expiredRecordExists() {
        return idempotencyRecordRepository.findByIdempotencyKeyAndCustomer_Email(IDEMPOTENCY_KEY, customer.getEmail())
                .isPresent();
    }
}
