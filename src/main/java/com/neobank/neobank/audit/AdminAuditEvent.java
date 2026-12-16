package com.neobank.neobank.audit;

import com.neobank.neobank.admin.Admin;
import com.neobank.neobank.customer.Customer;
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

    // The customer whose data the Admin looked at; null for a sign-in or a search across customers
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "subject_customer_id", updatable = false)
    private Customer subjectCustomer;

    private AdminAuditEvent(
            Admin admin,
            @Nullable Customer subjectCustomer,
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
        this.subjectCustomer = subjectCustomer;
    }

    static AdminAuditEvent createNew(
            Admin admin,
            @Nullable Customer subjectCustomer,
            AuditEventType eventType,
            @Nullable AuditTargetType targetType,
            @Nullable String targetReference,
            @Nullable String details,
            @Nullable String ip,
            @Nullable String userAgent,
            Instant createdAt
    ) {
        return new AdminAuditEvent(admin, subjectCustomer, eventType, targetType, targetReference, details, ip, userAgent, createdAt);
    }
}
