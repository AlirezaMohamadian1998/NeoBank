package com.neobank.neobank.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

// The notification consumer's inbox: events already emailed, kept as long as Kafka keeps the events
@Entity
@Table(name = "processed_notification_events")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProcessedNotificationEvent {

    @Id
    @Column(name = "event_id")
    private UUID eventId;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;
}
