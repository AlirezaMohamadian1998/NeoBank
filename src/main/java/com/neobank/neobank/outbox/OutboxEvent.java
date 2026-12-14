package com.neobank.neobank.outbox;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Getter
@Table(name = "outbox_events")
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxEvent {

    @Id
    private UUID id;

    // Assigned by the database, so rows can be published in the order they were written
    @Column(insertable = false, updatable = false)
    private Long position;

    @Enumerated(EnumType.STRING)
    @Column(name = "aggregatetype", nullable = false, updatable = false, length = 64)
    private AggregateType aggregateType;

    @Column(name = "aggregateid", nullable = false, updatable = false, length = 64)
    private String aggregateId;

    @Column(nullable = false, updatable = false, length = 64)
    private String type;

    @Column(nullable = false, updatable = false)
    private int eventVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false)
    private String payload;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant publishedAt;

    static OutboxEvent createNew(
            AggregateType aggregateType,
            String aggregateId,
            String type,
            int eventVersion,
            String payload,
            Instant createdAt
    ) {
        if (aggregateType == null) {
            throw new IllegalArgumentException("Aggregate type must not be null");
        }

        if (aggregateId == null || aggregateId.isBlank()) {
            throw new IllegalArgumentException("Aggregate id must not be blank");
        }

        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("Event type must not be blank");
        }

        if (eventVersion < 1) {
            throw new IllegalArgumentException("Event version must be positive");
        }

        return new OutboxEvent(UUID.randomUUID(), null, aggregateType, aggregateId, type, eventVersion, payload, createdAt, null);
    }

    void markPublished(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }
}
