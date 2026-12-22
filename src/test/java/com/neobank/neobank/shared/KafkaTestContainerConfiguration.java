package com.neobank.neobank.shared;

import com.neobank.neobank.outbox.OutboxPublisher;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;

// Only the tests that need a broker import this, so most cached contexts start no Kafka
@TestConfiguration(proxyBeanMethods = false)
public class KafkaTestContainerConfiguration {

    @Bean
    @ServiceConnection
    public KafkaContainer kafka() {
        // The native image sometimes crashes at startup on CI; a healthy one is up in seconds, so give up early and start another
        return new KafkaContainer("apache/kafka-native:4.2.1")
                .withStartupTimeout(Duration.ofSeconds(30))
                .withStartupAttempts(3);
    }

    @Bean
    public NotificationDelivery notificationDelivery(OutboxPublisher outboxPublisher, JdbcTemplate jdbcTemplate) {
        return new NotificationDelivery(outboxPublisher, jdbcTemplate);
    }

    @Bean
    public KafkaDeadLetterProbe kafkaDeadLetterProbe(
            KafkaTemplate<String, String> kafkaTemplate,
            ConsumerFactory<String, String> consumerFactory
    ) {
        return new KafkaDeadLetterProbe(kafkaTemplate, consumerFactory);
    }

    // application-integration turns topic creation and listeners off for the contexts without a broker
    @Bean
    public DynamicPropertyRegistrar kafkaTopicCreationAndListeners() {
        return registry -> {
            registry.add("spring.kafka.admin.auto-create", () -> true);
            registry.add("spring.kafka.listener.auto-startup", () -> true);
        };
    }
}
