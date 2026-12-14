package com.neobank.neobank.shared;

import com.neobank.neobank.auth.LinkTokens;
import com.neobank.neobank.outbox.OutboxPublisher;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;

import static org.awaitility.Awaitility.await;

// Tests run without the scheduler, so this does the publisher's job and waits for the consumer
public class NotificationDelivery {

    private final OutboxPublisher outboxPublisher;

    private final JdbcTemplate jdbcTemplate;

    public NotificationDelivery(OutboxPublisher outboxPublisher, JdbcTemplate jdbcTemplate) {
        this.outboxPublisher = outboxPublisher;
        this.jdbcTemplate = jdbcTemplate;
    }

    // Returns once every event for this email is handled, mail sent or skipped by a cooldown
    public void deliverEventsFor(String email) {
        outboxPublisher.publishPendingEvents();
        await().atMost(Duration.ofSeconds(20)).until(() -> jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM outbox_events o
                WHERE o.aggregateid = ?
                  AND NOT EXISTS (SELECT 1 FROM processed_notification_events p WHERE p.event_id = o.id)
                """, Integer.class, LinkTokens.hash(email)) == 0);
    }
}
