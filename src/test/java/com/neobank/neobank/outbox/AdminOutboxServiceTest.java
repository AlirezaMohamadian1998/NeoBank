package com.neobank.neobank.outbox;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AdminOutboxServiceTest {

    @Test
    void deadLettersAreUnavailableWhileKafkaIsDown() {
        // Nothing listens on port 1
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:1"))) {
            AdminOutboxService adminOutboxService = new AdminOutboxService(mock(OutboxEventRepository.class), admin);

            assertThatThrownBy(adminOutboxService::getDeadLetters).isInstanceOf(KafkaUnavailableException.class);
        }
    }
}
