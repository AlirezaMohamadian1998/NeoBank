package com.neobank.neobank.audit;

import com.neobank.neobank.customer.Customer;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

import java.time.Instant;

@Entity
@Getter
@DiscriminatorValue("CUSTOMER")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CustomerAuditEvent extends AuditEvent {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", updatable = false)
    private Customer customer;

    private CustomerAuditEvent(
            Customer customer,
            AuditEventType eventType,
            @Nullable AuditTargetType targetType,
            @Nullable String targetReference,
            @Nullable String details,
            @Nullable String ip,
            @Nullable String userAgent,
            Instant createdAt
    ) {
        super(eventType, targetType, targetReference, details, ip, userAgent, createdAt);
        this.customer = customer;
    }

    static CustomerAuditEvent createNew(
            Customer customer,
            AuditEventType eventType,
            @Nullable AuditTargetType targetType,
            @Nullable String targetReference,
            @Nullable String details,
            @Nullable String ip,
            @Nullable String userAgent,
            Instant createdAt
    ) {
        return new CustomerAuditEvent(customer, eventType, targetType, targetReference, details, ip, userAgent, createdAt);
    }
}
