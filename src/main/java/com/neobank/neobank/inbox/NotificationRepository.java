package com.neobank.neobank.inbox;

import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    // 0 when a Notification with the same (customer, kind, reference, due_date) already exists,
    // so Kafka redeliveries and reminder reruns stay idempotent without a processed-events table.
    @Modifying
    @Query(value = """
            INSERT INTO notifications (
                notification_reference, customer_id, kind, reference, due_date, title, message, created_at
            )
            VALUES (
                :notificationReference, :customerId, :kind, :reference, CAST(:dueDate AS DATE), :title, :message, :createdAt
            )
            ON CONFLICT ON CONSTRAINT uk_notifications_dedupe DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("notificationReference") String notificationReference,
            @Param("customerId") Long customerId,
            @Param("kind") String kind,
            @Param("reference") String reference,
            @Param("dueDate") @Nullable LocalDate dueDate,
            @Param("title") String title,
            @Param("message") String message,
            @Param("createdAt") Instant createdAt
    );
}
