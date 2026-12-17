package com.neobank.neobank.application;

import com.neobank.neobank.admin.Admin;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.shared.persistence.BaseEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.Instant;

@Entity
@Getter
@Table(name = "applications")
@Inheritance(strategy = InheritanceType.JOINED)
@DiscriminatorColumn(name = "kind", length = 32)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public abstract class Application extends BaseEntity {

    @Column(nullable = false, unique = true, updatable = false, length = 32)
    private String applicationReference;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, updatable = false)
    private Customer customer;

    // Never EXPIRED here: getStatus(now) derives that from expiresAt
    @Getter(AccessLevel.NONE)
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ApplicationStatus status;

    @Column(nullable = false, updatable = false)
    private Instant submittedAt;

    // Fixed at submission, so changing the validity later doesn't expire Applications already submitted
    @Column(nullable = false, updatable = false)
    private Instant expiresAt;

    private Instant decidedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "decided_by_admin_id")
    private Admin decidedBy;

    @Column(length = 500)
    private String declineReason;

    @Column(nullable = false)
    private boolean declinedAutomatically;

    protected Application(String applicationReference, Customer customer, Instant submittedAt, Duration validity) {
        if(applicationReference == null || !applicationReference.matches("[0-9a-f]{32}")) {
            throw new IllegalArgumentException("Application reference must be exactly 32 hexadecimal characters");
        }

        if(customer == null) {
            throw new IllegalArgumentException("Customer cannot be null");
        }

        if(submittedAt == null) {
            throw new IllegalArgumentException("Submission time cannot be null");
        }

        if(validity == null || !validity.isPositive()) {
            throw new IllegalArgumentException("Validity must be positive");
        }

        this.applicationReference = applicationReference;
        this.customer = customer;
        this.status = ApplicationStatus.PENDING;
        this.submittedAt = submittedAt;
        this.expiresAt = submittedAt.plus(validity);
    }

    public abstract ApplicationKind getKind();

    public ApplicationStatus getStatus(Instant now) {
        return status == ApplicationStatus.PENDING && !now.isBefore(expiresAt) ? ApplicationStatus.EXPIRED : status;
    }

    public void cancel(Instant now) {
        ensurePending(now);

        status = ApplicationStatus.CANCELLED;
        decidedAt = now;
    }

    public void decline(Admin admin, String reason, boolean automatically, Instant now) {
        if(admin == null) {
            throw new IllegalArgumentException("Admin cannot be null");
        }

        if(reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Decline reason cannot be blank");
        }

        ensurePending(now);

        status = ApplicationStatus.DECLINED;
        decidedBy = admin;
        declineReason = reason.trim();
        declinedAutomatically = automatically;
        decidedAt = now;
    }

    protected void markApproved(Admin admin, Instant now) {
        if(admin == null) {
            throw new IllegalArgumentException("Admin cannot be null");
        }

        ensurePending(now);

        status = ApplicationStatus.APPROVED;
        decidedBy = admin;
        decidedAt = now;
    }

    private void ensurePending(Instant now) {
        if(getStatus(now) != ApplicationStatus.PENDING) {
            throw new ApplicationNotPendingException("Application is no longer pending");
        }
    }
}
