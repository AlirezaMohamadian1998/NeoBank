package com.neobank.neobank.outbox;

import com.neobank.neobank.audit.AuditLogService;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class DeadLetterServiceTest {

    @Test
    void deadLettersAreUnavailableWhileKafkaIsDown() {
        // Nothing listens on port 1
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:1"))) {
            DeadLetterService deadLetterService = new DeadLetterService(
                    admin, mock(), mock(), mock(AuditLogService.class));

            assertThatThrownBy(deadLetterService::getDeadLetters).isInstanceOf(KafkaUnavailableException.class);
        }
    }
}
