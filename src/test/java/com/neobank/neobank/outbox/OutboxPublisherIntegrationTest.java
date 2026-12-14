package com.neobank.neobank.outbox;

import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("integration")
@Import({PostgresTestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class OutboxPublisherIntegrationTest {

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private OutboxPublisher outboxPublisher;

    @Autowired
    private OutboxCleanupJob outboxCleanupJob;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    private KafkaAdmin kafkaAdmin;

    @Autowired
    private ObjectMapper objectMapper;

    private String aggregateId;

    @BeforeEach
    void setUp() {
        outboxEventRepository.deleteAll();
        aggregateId = UUID.randomUUID().toString();
    }

    @Test
    void publishedEventsKeepTheirOrderKeyAndHeaders() {
        transactionTemplate.executeWithoutResult(status -> {
            outboxService.record(AggregateType.TRANSFER, aggregateId, "TestEvent", 1, Map.of("n", 1));
            outboxService.record(AggregateType.TRANSFER, aggregateId, "TestEvent", 1, Map.of("n", 2));
            outboxService.record(AggregateType.TRANSFER, aggregateId, "OtherEvent", 2, Map.of("n", 3));
        });

        outboxPublisher.publishPendingEvents();

        List<ConsumerRecord<String, String>> records = consumeFor(AggregateType.TRANSFER, 3);
        assertThat(records).extracting(this::n).containsExactly(1, 2, 3);
        assertThat(records).extracting(ConsumerRecord::key).containsOnly(aggregateId);

        ConsumerRecord<String, String> last = records.getLast();
        assertThat(header(last, OutboxPublisher.EVENT_TYPE_HEADER)).isEqualTo("OtherEvent");
        assertThat(header(last, OutboxPublisher.EVENT_VERSION_HEADER)).isEqualTo("2");
        assertThat(outboxEventRepository.findById(UUID.fromString(header(last, OutboxPublisher.EVENT_ID_HEADER))))
                .get()
                .extracting(OutboxEvent::getPublishedAt)
                .isNotNull();
    }

    @Test
    void anEventIsPublishedOnlyOnce() {
        recordTransferEvent(1);
        outboxPublisher.publishPendingEvents();

        recordTransferEvent(2);
        outboxPublisher.publishPendingEvents();

        assertThat(consumeFor(AggregateType.TRANSFER, 2)).extracting(this::n).containsExactly(1, 2);
        assertThat(outboxEventRepository.findAll()).allSatisfy(event -> assertThat(event.getPublishedAt()).isNotNull());
    }

    @Test
    void anEventRecordedInARolledBackTransactionIsNeverStored() {
        transactionTemplate.executeWithoutResult(status -> {
            outboxService.record(AggregateType.TRANSFER, aggregateId, "TestEvent", 1, Map.of("n", 1));
            status.setRollbackOnly();
        });

        assertThat(outboxEventRepository.count()).isZero();
    }

    @Test
    void recordingOutsideATransactionIsRejected() {
        assertThatThrownBy(() -> outboxService.record(AggregateType.TRANSFER, aggregateId, "TestEvent", 1, Map.of("n", 1)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void cleanupDeletesOnlyEventsPublishedBeforeTheRetention() {
        recordTransferEvent(1);
        recordTransferEvent(2);
        outboxPublisher.publishPendingEvents();
        recordTransferEvent(3);

        List<OutboxEvent> published = outboxEventRepository.findAll().stream()
                .filter(event -> event.getPublishedAt() != null)
                .toList();
        OutboxEvent old = published.getFirst();
        jdbcTemplate.update(
                "UPDATE outbox_events SET published_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minus(Duration.ofDays(8))),
                old.getId()
        );

        outboxCleanupJob.deletePublishedEvents();

        assertThat(outboxEventRepository.findById(old.getId())).isEmpty();
        assertThat(outboxEventRepository.count()).isEqualTo(2);
    }

    @Test
    void everyTopicAndItsDeadLetterTopicExistWithTheirPartitions() {
        for (AggregateType type : AggregateType.values()) {
            Map<String, TopicDescription> topics = kafkaAdmin.describeTopics(type.getTopic(), type.getTopic() + ".DLT");

            assertThat(topics.values()).allSatisfy(topic ->
                    assertThat(topic.partitions()).hasSize(type.getPartitions()));
        }
    }

    private void recordTransferEvent(int n) {
        transactionTemplate.executeWithoutResult(status ->
                outboxService.record(AggregateType.TRANSFER, aggregateId, "TestEvent", 1, Map.of("n", n)));
    }

    // Other tests publish to the same topic, so only this test's key counts
    private List<ConsumerRecord<String, String>> consumeFor(AggregateType type, int expected) {
        Properties overrides = new Properties();
        overrides.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        List<ConsumerRecord<String, String>> records = new ArrayList<>();
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("test-" + aggregateId, null, null, overrides)) {
            consumer.subscribe(List.of(type.getTopic()));
            Instant deadline = Instant.now().plusSeconds(15);
            while (records.size() < expected && Instant.now().isBefore(deadline)) {
                consumer.poll(Duration.ofMillis(500)).forEach(record -> {
                    if (aggregateId.equals(record.key())) {
                        records.add(record);
                    }
                });
            }
        }
        return records;
    }

    private int n(ConsumerRecord<String, String> record) {
        return objectMapper.readTree(record.value()).get("n").asInt();
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }
}
