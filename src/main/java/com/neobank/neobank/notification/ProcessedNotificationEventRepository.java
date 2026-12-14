package com.neobank.neobank.notification;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ProcessedNotificationEventRepository extends JpaRepository<ProcessedNotificationEvent, UUID> {

    // 0 when the event was already handled, so a redelivered event is skipped without an exception
    @Modifying
    @Query(value = """
            INSERT INTO processed_notification_events (event_id, processed_at)
            VALUES (:eventId, :processedAt)
            ON CONFLICT (event_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("eventId") UUID eventId, @Param("processedAt") Instant processedAt);

    @Query("""
            select e.eventId from ProcessedNotificationEvent e
            where e.processedAt < :cutoff
            order by e.processedAt
            """)
    List<UUID> findIdsProcessedBefore(@Param("cutoff") Instant cutoff, Pageable pageable);
}
