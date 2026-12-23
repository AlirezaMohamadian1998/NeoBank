package com.neobank.neobank.outbox;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.listener.BatchListenerFailedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.function.Consumer;

@Component
@RequiredArgsConstructor
public class EventBatchHandler {

    private final TransactionTemplate transactionTemplate;

    // Handles all events in one transaction, because a commit per event is what limits a consumer. If one fails, everything is
    // rolled back and handled again one by one, so only the failing event is retried and dead-lettered.
    public void handle(List<ConsumerRecord<String, String>> events, Consumer<ConsumerRecord<String, String>> handler) {
        try {
            transactionTemplate.executeWithoutResult(status -> events.forEach(handler));
        } catch (RuntimeException e) {
            handleOneByOne(events, handler);
        }
    }

    private void handleOneByOne(List<ConsumerRecord<String, String>> events, Consumer<ConsumerRecord<String, String>> handler) {
        for (int i = 0; i < events.size(); i++) {
            ConsumerRecord<String, String> event = events.get(i);
            try {
                transactionTemplate.executeWithoutResult(status -> handler.accept(event));
            } catch (RuntimeException e) {
                // Tells the error handler which event failed: the ones before it are committed, the rest is delivered again
                throw new BatchListenerFailedException("Could not handle event", e, i);
            }
        }
    }
}
