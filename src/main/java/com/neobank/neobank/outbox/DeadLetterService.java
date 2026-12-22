package com.neobank.neobank.outbox;

import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.outbox.dto.DeadLetterTopicResponse;
import com.neobank.neobank.outbox.dto.DeadLettersResponse;
import com.neobank.neobank.outbox.dto.DeadLettersRetryResponse;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.DeleteRecordsOptions;
import org.apache.kafka.clients.admin.ListOffsetsOptions;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.admin.RecordsToDelete;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Lazy;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
public class DeadLetterService {

    private static final int TIMEOUT_MILLIS = 5000;

    private final Admin kafkaAdminClient;

    private final ConsumerFactory<String, String> consumerFactory;

    private final KafkaTemplate<String, String> kafkaTemplate;

    private final AuditLogService auditLogService;

    public DeadLetterService(
            @Lazy Admin kafkaAdminClient,
            ConsumerFactory<String, String> consumerFactory,
            KafkaTemplate<String, String> kafkaTemplate,
            AuditLogService auditLogService
    ) {
        this.kafkaAdminClient = kafkaAdminClient;
        this.consumerFactory = consumerFactory;
        this.kafkaTemplate = kafkaTemplate;
        this.auditLogService = auditLogService;
    }

    public DeadLettersResponse getDeadLetters() {
        Map<TopicPartition, Long> firstOffsets = deadLetterOffsets(OffsetSpec.earliest());
        Map<TopicPartition, Long> endOffsets = deadLetterOffsets(OffsetSpec.latest());

        List<DeadLetterTopicResponse> topics = Arrays.stream(AggregateType.values())
                .map(type -> new DeadLetterTopicResponse(
                        type.getTopic(),
                        deadLetterPartitions(type).stream()
                                .mapToLong(partition -> endOffsets.get(partition) - firstOffsets.get(partition))
                                .sum()
                ))
                .toList();

        return new DeadLettersResponse(topics.stream().mapToLong(DeadLetterTopicResponse::waiting).sum(), topics);
    }

    // Deletes the Dead Letters only after Kafka has taken every event. A failure in between sends them again on the next retry,
    // which is safe because every consumer skips what it has already handled.
    public DeadLettersRetryResponse retryDeadLetters(String adminPrincipalName) {
        Map<TopicPartition, Long> firstOffsets = deadLetterOffsets(OffsetSpec.earliest());
        // Fixed before sending, so an event that fails again right away waits for the next retry
        Map<TopicPartition, Long> endOffsets = deadLetterOffsets(OffsetSpec.latest());

        endOffsets.entrySet().removeIf(end -> end.getValue().equals(firstOffsets.get(end.getKey())));

        Collection<ProducerRecord<String, String>> events = readDeadLetteredEvents(firstOffsets, endOffsets);
        send(events);

        Map<TopicPartition, RecordsToDelete> retried = endOffsets.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, end -> RecordsToDelete.beforeOffset(end.getValue())));
        await(kafkaAdminClient.deleteRecords(retried, new DeleteRecordsOptions().timeoutMs(TIMEOUT_MILLIS)).all());

        auditLogService.recordAdminAction(
                adminPrincipalName, null, AuditEventType.DEAD_LETTERS_RETRIED, null, null, Map.of("retriedEvents", events.size()));

        return new DeadLettersRetryResponse(events.size());
    }

    private Map<TopicPartition, Long> deadLetterOffsets(OffsetSpec offsetSpec) {
        Map<TopicPartition, OffsetSpec> request = Arrays.stream(AggregateType.values())
                .flatMap(type -> deadLetterPartitions(type).stream())
                .collect(Collectors.toMap(Function.identity(), partition -> offsetSpec));

        return await(kafkaAdminClient.listOffsets(request, new ListOffsetsOptions().timeoutMs(TIMEOUT_MILLIS)).all())
                .entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().offset()));
    }

    // Two consumers of one topic each dead-letter the same event. Sending it once keeps a hopeless event from doubling on every retry.
    private Collection<ProducerRecord<String, String>> readDeadLetteredEvents(
            Map<TopicPartition, Long> firstOffsets,
            Map<TopicPartition, Long> endOffsets
    ) {
        Map<String, ProducerRecord<String, String>> eventsById = new LinkedHashMap<>();
        // No group id: the position comes from firstOffsets and is never committed
        try (Consumer<String, String> consumer = consumerFactory.createConsumer()) {
            consumer.assign(endOffsets.keySet());
            endOffsets.keySet().forEach(partition -> consumer.seek(partition, firstOffsets.get(partition)));

            while (endOffsets.entrySet().stream().anyMatch(end -> consumer.position(end.getKey()) < end.getValue())) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(TIMEOUT_MILLIS));
                if (records.isEmpty()) {
                    throw new KafkaUnavailableException("Kafka stopped answering while the Dead Letters were read", null);
                }
                for (ConsumerRecord<String, String> record : records) {
                    if (record.offset() < endOffsets.get(new TopicPartition(record.topic(), record.partition()))) {
                        eventsById.putIfAbsent(EventHeaders.readHeader(record, EventHeaders.ID), toOriginalRecord(record));
                    }
                }
            }
        }
        return eventsById.values();
    }

    private void send(Collection<ProducerRecord<String, String>> events) {
        try {
            CompletableFuture.allOf(events.stream()
                    .map(kafkaTemplate::send)
                    .toArray(CompletableFuture[]::new)
            ).join();
        } catch (KafkaException | CompletionException e) {
            throw new KafkaUnavailableException("Kafka didn't take every event, so all Dead Letters were kept", e);
        }
    }

    private static <T> T await(KafkaFuture<T> future) {
        try {
            return future.get();
        } catch (ExecutionException e) {
            throw new KafkaUnavailableException("Kafka didn't answer", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KafkaUnavailableException("Waiting for Kafka was interrupted", e);
        }
    }

    // Without the headers that say why it failed, which would pile up with every retry
    private static ProducerRecord<String, String> toOriginalRecord(ConsumerRecord<String, String> deadLetter) {
        AggregateType type = Arrays.stream(AggregateType.values())
                .filter(aggregateType -> aggregateType.getDeadLetterTopic().equals(deadLetter.topic()))
                .findFirst().orElseThrow();

        ProducerRecord<String, String> event = new ProducerRecord<>(type.getTopic(), deadLetter.key(), deadLetter.value());
        List.of(EventHeaders.ID, EventHeaders.TYPE, EventHeaders.VERSION)
                .forEach(name -> event.headers().add(deadLetter.headers().lastHeader(name)));
        return event;
    }

    private static List<TopicPartition> deadLetterPartitions(AggregateType type) {
        return IntStream.range(0, type.getPartitions())
                .mapToObj(partition -> new TopicPartition(type.getDeadLetterTopic(), partition))
                .toList();
    }
}
