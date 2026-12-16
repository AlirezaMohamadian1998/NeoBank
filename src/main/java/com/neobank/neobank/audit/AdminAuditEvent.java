package com.neobank.neobank.audit;

import com.neobank.neobank.admin.Admin;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

import java.time.Instant;

@Entity
@Getter
@DiscriminatorValue("ADMIN")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminAuditEvent extends AuditEvent {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "admin_id", updatable = false)
    private Admin admin;

    private AdminAuditEvent(
            Admin admin,
            AuditEventType eventType,
            @Nullable AuditTargetType targetType,
            @Nullable String targetReference,
            @Nullable String details,
            @Nullable String ip,
            @Nullable String userAgent,
            Instant createdAt
    ) {
        super(eventType, targetType, targetReference, details, ip, userAgent, createdAt);
        this.admin = admin;
    }

    static AdminAuditEvent createNew(
            Admin admin,
            AuditEventType eventType,
            @Nullable AuditTargetType targetType,
            @Nullable String targetReference,
            @Nullable String details,
            @Nullable String ip,
            @Nullable String userAgent,
            Instant createdAt
    ) {
        return new AdminAuditEvent(admin, eventType, targetType, targetReference, details, ip, userAgent, createdAt);
    }
}
