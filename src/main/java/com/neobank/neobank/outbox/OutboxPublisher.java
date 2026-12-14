package com.neobank.neobank.outbox;

import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@Component
@RequiredArgsConstructor
public class OutboxPublisher {

    public static final String EVENT_ID_HEADER = "event-id";

    public static final String EVENT_TYPE_HEADER = "event-type";

    public static final String EVENT_VERSION_HEADER = "event-version";

    private final OutboxEventRepository outboxEventRepository;

    private final KafkaTemplate<String, String> kafkaTemplate;

    private final OutboxProperties outboxProperties;

    private final Clock clock;

    // One publisher at a time keeps each key's events in order; the default 1m lockAtLeastFor would allow one run a minute.
    // A failed send rolls the batch back, so it is sent again on the next run: consumers must skip duplicates.
    @Scheduled(fixedDelayString = "${outbox.poll-interval:500ms}")
    @SchedulerLock(name = "outbox-publisher", lockAtMostFor = "5m", lockAtLeastFor = "0s")
    @Transactional
    public void publishPendingEvents() {
        List<OutboxEvent> events = outboxEventRepository.findUnpublishedForUpdate(outboxProperties.publishBatchSize());

        CompletableFuture.allOf(events.stream()
                .map(event -> kafkaTemplate.send(toRecord(event)))
                .toArray(CompletableFuture[]::new)
        ).join();

        Instant publishedAt = Instant.now(clock);
        events.forEach(event -> event.markPublished(publishedAt));
    }

    private static ProducerRecord<String, String> toRecord(OutboxEvent event) {
        var record = new ProducerRecord<>(event.getAggregateType().getTopic(), event.getAggregateId(), event.getPayload());
        record.headers()
                .add(EVENT_ID_HEADER, event.getId().toString().getBytes(StandardCharsets.UTF_8))
                .add(EVENT_TYPE_HEADER, event.getType().getBytes(StandardCharsets.UTF_8))
                .add(EVENT_VERSION_HEADER, String.valueOf(event.getEventVersion()).getBytes(StandardCharsets.UTF_8));
        return record;
    }
}
