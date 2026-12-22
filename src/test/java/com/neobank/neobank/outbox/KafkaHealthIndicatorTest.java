package com.neobank.neobank.outbox;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

class KafkaHealthIndicatorTest {

    @Test
    void anUnreachableBrokerIsReportedAsDownWithinSeconds() {
        // Nothing listens on port 1
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:1"))) {
            KafkaHealthIndicator indicator = new KafkaHealthIndicator(admin);

            assertTimeout(Duration.ofSeconds(5), () -> assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN));
        }
    }
}
