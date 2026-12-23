package com.neobank.neobank.outbox;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.listener.BatchListenerFailedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class EventBatchHandlerTest {

    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);

    private final EventBatchHandler eventBatchHandler = new EventBatchHandler(new TransactionTemplate(transactionManager));

    @Test
    void allEventsAreHandledInOrderInOneTransaction() {
        List<String> handled = new ArrayList<>();

        eventBatchHandler.handle(eventsOf("a", "b", "c"), event -> handled.add(event.value()));

        assertThat(handled).containsExactly("a", "b", "c");
        verify(transactionManager).commit(any());
        verify(transactionManager, never()).rollback(any());
    }

    @Test
    void aFailingEventIsReportedByItsPositionAfterTheOnesBeforeItAreCommitted() {
        List<String> handled = new ArrayList<>();

        assertThatThrownBy(() -> eventBatchHandler.handle(eventsOf("a", "b", "bad", "d"), event -> {
            if ("bad".equals(event.value())) {
                throw new IllegalStateException("Cannot handle this event");
            }
            handled.add(event.value());
        }))
                .isInstanceOfSatisfying(BatchListenerFailedException.class, e -> assertThat(e.getIndex()).isEqualTo(2))
                .hasCauseInstanceOf(IllegalStateException.class);

        // Once in the rolled back batch and once on their own; "d" is left for the next delivery
        assertThat(handled).containsExactly("a", "b", "a", "b");
        verify(transactionManager, times(2)).commit(any());
        verify(transactionManager, times(2)).rollback(any());
    }

    private static List<ConsumerRecord<String, String>> eventsOf(String... values) {
        return Stream.of(values).map(value -> new ConsumerRecord<>("topic", 0, 0L, "key", value)).toList();
    }
}
