package com.neobank.neobank.audit;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import java.time.Instant;

// Append-only: every column is set once, at insert. One table for both actors, told apart by actor_type
@Entity
@Getter
@Table(name = "audit_events")
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "actor_type", length = 16)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public abstract class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 48)
    private AuditEventType eventType;

    @Enumerated(EnumType.STRING)
    @Column(updatable = false, length = 32)
    private AuditTargetType targetType;

    @Column(updatable = false, length = 64)
    private String targetReference;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(updatable = false)
    private String details;

    @Column(updatable = false, length = 45)
    private String ip;

    @Column(updatable = false, length = 512)
    private String userAgent;

    protected AuditEvent(
            AuditEventType eventType,
            @Nullable AuditTargetType targetType,
            @Nullable String targetReference,
            @Nullable String details,
            @Nullable String ip,
            @Nullable String userAgent,
            Instant createdAt
    ) {
        this.eventType = eventType;
        this.targetType = targetType;
        this.targetReference = targetReference;
        this.details = details;
        this.ip = ip;
        this.userAgent = userAgent;
        this.createdAt = createdAt;
    }
}
