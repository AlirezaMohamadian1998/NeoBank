package com.neobank.neobank.idempotency;

import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import com.neobank.neobank.transaction.deposit.dto.DepositResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class IdempotencyRetentionIntegrationTest extends TransactionApiIntegrationTestSupport {

    private static final String SECOND_KEY = "22222222222222222222222222222222";

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private IdempotencyCleanupJob idempotencyCleanupJob;

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void recordsOlderThanTheRetentionAreDeletedAndNewerOnesKept() throws Exception {
        Instant start = Instant.parse("2026-03-01T10:00:00Z");
        mutableClock.setInstant(start);
        makeDeposit(IDEMPOTENCY_KEY, "100.00");

        mutableClock.setInstant(start.plusSeconds(3600));
        makeDeposit(SECOND_KEY, "200.00");

        mutableClock.setInstant(start.plusSeconds(24 * 3600 + 1));
        idempotencyCleanupJob.deleteExpiredRecords();

        assertThat(idempotencyRecordRepository.findByIdempotencyKeyAndCustomer_Email(IDEMPOTENCY_KEY, customer.getEmail()))
                .isEmpty();
        assertThat(idempotencyRecordRepository.findByIdempotencyKeyAndCustomer_Email(SECOND_KEY, customer.getEmail()))
                .isPresent();
    }

    @Test
    void replayingAKeyAfterTheRetentionCreatesANewTransaction() throws Exception {
        Instant start = Instant.parse("2026-03-01T10:00:00Z");
        mutableClock.setInstant(start);
        DepositResponse first = makeDeposit(IDEMPOTENCY_KEY, "100.00");

        mutableClock.setInstant(start.plusSeconds(24 * 3600 + 1));
        idempotencyCleanupJob.deleteExpiredRecords();

        DepositResponse second = makeDeposit(IDEMPOTENCY_KEY, "100.00");

        assertThat(second.transactionReference()).isNotEqualTo(first.transactionReference());
        assertThat(bankTransactionRepository.count()).isEqualTo(2);
    }

    private DepositResponse makeDeposit(String idempotencyKey, String amount) throws Exception {
        DepositRequest request = new DepositRequest(
                new BigDecimal(amount),
                "Deposit",
                CurrencyCode.TRY,
                null
        );
        String body = deposit(account.getAccountNumber(), request, idempotencyKey, customer.getEmail())
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readValue(body, DepositResponse.class);
    }
}
