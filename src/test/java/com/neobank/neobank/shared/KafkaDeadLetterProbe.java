package com.neobank.neobank.shared;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

// Subscribes to <topic>-dlt before sending so consumer group join time doesn't eat the dead-letter wait window
public class KafkaDeadLetterProbe {

    private final KafkaTemplate<String, String> kafkaTemplate;

    private final ConsumerFactory<String, String> consumerFactory;

    public KafkaDeadLetterProbe(KafkaTemplate<String, String> kafkaTemplate, ConsumerFactory<String, String> consumerFactory) {
        this.kafkaTemplate = kafkaTemplate;
        this.consumerFactory = consumerFactory;
    }

    public List<ConsumerRecord<String, String>> sendAndAwaitDeadLetterWithoutRetries(ProducerRecord<String, String> record) {
        String key = record.key();
        List<ConsumerRecord<String, String>> deadLettered = new ArrayList<>();
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("test-" + key, null)) {
            consumer.subscribe(List.of(record.topic() + "-dlt"));
            // join the group before sending, so the slow join on CI doesn't eat the window below
            Instant joinDeadline = Instant.now().plusSeconds(30);
            while (consumer.assignment().isEmpty() && Instant.now().isBefore(joinDeadline)) {
                consumer.poll(Duration.ofMillis(100));
            }
            kafkaTemplate.send(record);

            // the three retries alone would take 7 seconds
            Instant deadline = Instant.now().plusSeconds(6);
            while (deadLettered.isEmpty() && Instant.now().isBefore(deadline)) {
                consumer.poll(Duration.ofMillis(500)).forEach(received -> {
                    if (key.equals(received.key())) {
                        deadLettered.add(received);
                    }
                });
            }
        }
        return deadLettered;
    }
}
