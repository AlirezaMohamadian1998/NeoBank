package com.neobank.neobank.outbox;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

import java.time.Duration;
import java.util.Arrays;
import java.util.stream.Stream;

@Configuration
public class KafkaTopicConfig {

    private static final Duration RETENTION = Duration.ofDays(7);

    private static final Duration DEAD_LETTER_RETENTION = Duration.ofDays(14);

    // A dead-lettered record goes to the same partition number it came from, so each DLT has as many partitions
    @Bean
    public KafkaAdmin.NewTopics outboxTopics() {
        return new KafkaAdmin.NewTopics(Arrays.stream(AggregateType.values())
                .flatMap(type -> Stream.of(
                        topic(type.getTopic(), type.getPartitions(), RETENTION),
                        topic(type.getDeadLetterTopic(), type.getPartitions(), DEAD_LETTER_RETENTION)
                ))
                .toArray(NewTopic[]::new));
    }

    private static NewTopic topic(String name, int partitions, Duration retention) {
        return TopicBuilder.name(name)
                .partitions(partitions)
                .replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(retention.toMillis()))
                .build();
    }
}
