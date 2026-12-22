package com.neobank.neobank.outbox;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPublisher {

    private final OutboxEventRepository outboxEventRepository;

    private final KafkaTemplate<String, String> kafkaTemplate;

    private final OutboxProperties outboxProperties;

    private final Clock clock;

    // One publisher at a time keeps each key's events in order; the default 1m lockAtLeastFor would allow one run a minute.
    // A failed send leaves the whole batch unpublished, so it is sent again on the next run: consumers must skip duplicates.
    @Scheduled(fixedDelayString = "${outbox.poll-interval:500ms}")
    @SchedulerLock(name = "outbox-publisher", lockAtMostFor = "5m", lockAtLeastFor = "0s")
    @Transactional
    public void publishPendingEvents() {
        List<OutboxEvent> events = outboxEventRepository.findUnpublishedForUpdate(outboxProperties.publishBatchSize());

        try {
            CompletableFuture.allOf(events.stream()
                    .map(event -> kafkaTemplate.send(toRecord(event)))
                    .toArray(CompletableFuture[]::new)
            ).join();
        } catch (KafkaException | CompletionException e) {
            // Without the stack trace: this repeats on every run while Kafka is down
            log.warn("Could not publish {} outbox events starting with {}, retrying on the next run: {}",
                    events.size(), events.getFirst().getId(), NestedExceptionUtils.getMostSpecificCause(e).getMessage());
            return;
        }

        Instant publishedAt = Instant.now(clock);
        events.forEach(event -> event.markPublished(publishedAt));
    }

    private static ProducerRecord<String, String> toRecord(OutboxEvent event) {
        var record = new ProducerRecord<>(event.getAggregateType().getTopic(), event.getAggregateId(), event.getPayload());
        record.headers()
                .add(EventHeaders.ID, event.getId().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, event.getType().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, String.valueOf(event.getEventVersion()).getBytes(StandardCharsets.UTF_8));
        return record;
    }
}
