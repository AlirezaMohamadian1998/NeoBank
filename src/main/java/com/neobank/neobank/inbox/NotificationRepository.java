package com.neobank.neobank.inbox;

import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    long countByCustomer_EmailAndReadAtIsNull(String email);

    Optional<Notification> findByNotificationReferenceAndCustomer_Email(String notificationReference, String email);

    Page<Notification> findByCustomer_Email(String email, Pageable pageable);

    Page<Notification> findByCustomer_EmailAndReadAtIsNull(String email, Pageable pageable);

    // 0 when a Notification with the same (customer, kind, target_reference, due_date) already exists,
    // so Kafka redeliveries and reminder reruns stay idempotent without a processed-events table.
    @Modifying
    @Query(value = """
            INSERT INTO notifications (
                notification_reference, customer_id, kind, target_reference, due_date, title, message, created_at
            )
            VALUES (
                :notificationReference, :customerId, :kind, :targetReference, CAST(:dueDate AS DATE), :title, :message, :createdAt
            )
            ON CONFLICT ON CONSTRAINT uk_notifications_dedupe DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("notificationReference") String notificationReference,
            @Param("customerId") Long customerId,
            @Param("kind") String kind,
            @Param("targetReference") String targetReference,
            @Param("dueDate") @Nullable LocalDate dueDate,
            @Param("title") String title,
            @Param("message") String message,
            @Param("createdAt") Instant createdAt
    );

    @Modifying
    @Query("""
            UPDATE Notification n
            SET n.readAt = :now
            WHERE n.customer.id = (SELECT c.id FROM Customer c WHERE c.email = :email)
              AND n.readAt IS NULL
            """)
    void markAllRead(@Param("email") String email, @Param("now") Instant now);

    @Query("""
            select n.id from Notification n
            where n.createdAt < :cutoff
            order by n.createdAt
            """)
    List<Long> findIdsCreatedBefore(@Param("cutoff") Instant cutoff, Pageable pageable);
}
