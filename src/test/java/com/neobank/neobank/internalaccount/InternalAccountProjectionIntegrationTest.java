package com.neobank.neobank.internalaccount;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.ledger.InternalEntryPosted;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.EventHeaders;
import com.neobank.neobank.outbox.OutboxEvent;
import com.neobank.neobank.outbox.OutboxEventRepository;
import com.neobank.neobank.outbox.OutboxPublisher;
import com.neobank.neobank.shared.KafkaDeadLetterProbe;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.TestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionIntegrationTestSupport;
import com.neobank.neobank.transaction.deposit.DepositService;
import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class InternalAccountProjectionIntegrationTest extends TransactionIntegrationTestSupport {

    private static final BigDecimal STARTING_BALANCE = new BigDecimal("10000.00");

    @Autowired
    private DepositService depositService;

    @Autowired
    private OutboxPublisher outboxPublisher;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    private KafkaDeadLetterProbe kafkaDeadLetterProbe;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void clearOutbox() {
        outboxEventRepository.deleteAll();
    }

    @Test
    void parallelDepositsInOneCurrencyAllSucceedAndTheProjectedBalanceCatchesUp() throws Exception {
        int deposits = 10;
        List<Account> accounts = new ArrayList<>();
        for (int i = 0; i < deposits; i++) {
            accounts.add(accountRepository.save(Account.createNew(
                    "1000000000%04d".formatted(i),
                    "a%031d".formatted(i),
                    "Account " + i,
                    AccountType.CURRENT,
                    customer,
                    CurrencyCode.TRY
            )));
        }
        long settlementVersionBefore = settlementVersion();

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(deposits);
        try {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < deposits; i++) {
                String accountNumber = accounts.get(i).getAccountNumber();
                String idempotencyKey = "%032x".formatted(i + 1);
                results.add(executor.submit(() -> {
                    start.await();
                    return depositService.deposit(depositOf("100.00"), accountNumber, customer.getEmail(), idempotencyKey);
                }));
            }
            start.countDown();

            for (Future<?> result : results) {
                result.get();
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(settlementVersion()).isEqualTo(settlementVersionBefore);

        outboxPublisher.publishPendingEvents();

        awaitProjectedEntries(deposits);
        assertThat(settlementBalance()).isEqualByComparingTo(STARTING_BALANCE.add(new BigDecimal("1000.00")));
    }

    @Test
    void aRedeliveredEventIsAppliedOnlyOnce() {
        depositService.deposit(depositOf("100.00"), account.getAccountNumber(), customer.getEmail(), "%032x".formatted(1));
        OutboxEvent first = outboxEventRepository.findAll().stream()
                .filter(event -> InternalEntryPosted.TYPE.equals(event.getType()))
                .findFirst().orElseThrow();
        outboxPublisher.publishPendingEvents();
        awaitProjectedEntries(1);

        ProducerRecord<String, String> redelivery = new ProducerRecord<>(
                AggregateType.INTERNAL_ACCOUNT.getTopic(),
                internalAccountTRY.getLedgerAccount().getLedgerReference(),
                first.getPayload()
        );
        redelivery.headers()
                .add(EventHeaders.ID, first.getId().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, first.getType().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, String.valueOf(first.getEventVersion()).getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(redelivery);
        depositService.deposit(depositOf("50.00"), account.getAccountNumber(), customer.getEmail(), "%032x".formatted(2));
        outboxPublisher.publishPendingEvents();

        // the redelivery shares the second event's key, so it is handled before the second event is projected
        awaitProjectedEntries(2);
        assertThat(settlementBalance()).isEqualByComparingTo(STARTING_BALANCE.add(new BigDecimal("150.00")));
    }

    @Test
    void anEventThatKeepsFailingGoesToTheDeadLetterTopic() {
        String key = UUID.randomUUID().toString();
        String payload = objectMapper.writeValueAsString(new InternalEntryPosted(
                "f".repeat(32), "e".repeat(32), key, EntryDirection.DEBIT, new BigDecimal("1.00"), CurrencyCode.TRY
        ));

        ProducerRecord<String, String> record = new ProducerRecord<>(AggregateType.INTERNAL_ACCOUNT.getTopic(), key, payload);
        record.headers()
                .add(EventHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, InternalEntryPosted.TYPE.getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, String.valueOf(InternalEntryPosted.VERSION).getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record);

        try (Consumer<String, String> consumer = consumerFactory.createConsumer("test-" + key, null)) {
            consumer.subscribe(List.of(AggregateType.INTERNAL_ACCOUNT.getTopic() + "-dlt"));
            List<ConsumerRecord<String, String>> deadLettered = new ArrayList<>();
            Instant deadline = Instant.now().plusSeconds(30);
            while (deadLettered.isEmpty() && Instant.now().isBefore(deadline)) {
                consumer.poll(Duration.ofMillis(500)).forEach(received -> {
                    if (key.equals(received.key())) {
                        deadLettered.add(received);
                    }
                });
            }

            assertThat(deadLettered).singleElement().satisfies(received -> assertThat(received.value()).isEqualTo(payload));
        }
    }

    @Test
    void anUnknownEventTypeIsDeadLetteredWithoutRetries() {
        String key = UUID.randomUUID().toString();
        ProducerRecord<String, String> record = new ProducerRecord<>(AggregateType.INTERNAL_ACCOUNT.getTopic(), key, "{}");
        record.headers()
                .add(EventHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, "UnknownEvent".getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, "1".getBytes(StandardCharsets.UTF_8));

        assertThat(kafkaDeadLetterProbe.sendAndAwaitDeadLetterWithoutRetries(record)).hasSize(1);
    }

    @Test
    void anUnknownEventVersionIsDeadLetteredWithoutRetries() {
        String key = UUID.randomUUID().toString();
        ProducerRecord<String, String> record = new ProducerRecord<>(AggregateType.INTERNAL_ACCOUNT.getTopic(), key, "{}");
        record.headers()
                .add(EventHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, InternalEntryPosted.TYPE.getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, "99".getBytes(StandardCharsets.UTF_8));

        assertThat(kafkaDeadLetterProbe.sendAndAwaitDeadLetterWithoutRetries(record)).hasSize(1);
    }

    private void awaitProjectedEntries(int count) {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM projected_internal_entries", Integer.class))
                        .isEqualTo(count));
    }

    private BigDecimal settlementBalance() {
        return ledgerAccountRepository.findById(internalAccountTRY.getLedgerAccount().getId()).orElseThrow().getBalance();
    }

    private long settlementVersion() {
        return jdbcTemplate.queryForObject(
                "SELECT version FROM ledger_accounts WHERE id = ?", Long.class, internalAccountTRY.getLedgerAccount().getId());
    }

    private static DepositRequest depositOf(String amount) {
        return new DepositRequest(new BigDecimal(amount), null, CurrencyCode.TRY, null);
    }
}
