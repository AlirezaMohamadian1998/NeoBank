package com.neobank.neobank.outbox;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.DescribeClusterOptions;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

// Spring Boot has no health check for Kafka
@Component
public class KafkaHealthIndicator extends AbstractHealthIndicator {

    private static final int TIMEOUT_MILLIS = 2000;

    private final Admin kafkaAdminClient;

    public KafkaHealthIndicator(@Lazy Admin kafkaAdminClient) {
        super("Kafka health check failed");
        this.kafkaAdminClient = kafkaAdminClient;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) throws Exception {
        int brokers = kafkaAdminClient.describeCluster(new DescribeClusterOptions().timeoutMs(TIMEOUT_MILLIS)).nodes().get().size();
        builder.up().withDetail("brokers", brokers);
    }
}
