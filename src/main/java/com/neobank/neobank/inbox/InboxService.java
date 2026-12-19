package com.neobank.neobank.inbox;

import com.neobank.neobank.inbox.dto.NotificationResponse;
import com.neobank.neobank.inbox.dto.UnreadCountResponse;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class InboxService {

    private final NotificationRepository notificationRepository;

    private final ReferenceGenerator referenceGenerator;

    private final Clock clock;

    @Transactional
    public boolean add(
            Long customerId,
            NotificationKind kind,
            String targetReference,
            @Nullable LocalDate dueDate,
            String title,
            String message
    ) {
        if (customerId == null) {
            throw new IllegalArgumentException("Customer id cannot be null");
        }

        if (kind == null) {
            throw new IllegalArgumentException("Notification kind cannot be null");
        }

        if (targetReference == null || targetReference.isBlank()) {
            throw new IllegalArgumentException("Target reference cannot be blank");
        }

        if (kind.requiresDueDate() != (dueDate != null)) {
            throw new IllegalArgumentException(kind.requiresDueDate()
                    ? "Due date is required for " + kind
                    : "Due date must be null for " + kind);
        }

        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Title cannot be blank");
        }

        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("Message cannot be blank");
        }

        return notificationRepository.insertIfAbsent(
                referenceGenerator.generate(),
                customerId,
                kind.name(),
                targetReference,
                dueDate,
                title,
                message,
                Instant.now(clock)
        ) > 0;
    }

    @Transactional(readOnly = true)
    public Page<NotificationResponse> getNotifications(String customerEmail, boolean unreadOnly, Pageable pageable) {
        // The order is fixed newest-first, so a client's sort parameter is ignored
        Pageable newestFirst = PageRequest.of(
                pageable.getPageNumber(),
                pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "createdAt", "id")
        );
        Page<Notification> page = unreadOnly
                ? notificationRepository.findByCustomer_EmailAndReadAtIsNull(customerEmail, newestFirst)
                : notificationRepository.findByCustomer_Email(customerEmail, newestFirst);
        return page.map(InboxService::toResponse);
    }

    @Transactional(readOnly = true)
    public UnreadCountResponse getUnreadCount(String customerEmail) {
        return new UnreadCountResponse(notificationRepository.countByCustomer_EmailAndReadAtIsNull(customerEmail));
    }

    @Transactional
    public NotificationResponse markRead(String notificationReference, String customerEmail) {
        Notification notification = notificationRepository
                .findByNotificationReferenceAndCustomer_Email(notificationReference, customerEmail)
                .orElseThrow(() -> new NotificationNotFoundException("Notification not found"));

        notification.markRead(Instant.now(clock));
        return toResponse(notification);
    }

    @Transactional
    public void markAllRead(String customerEmail) {
        notificationRepository.markAllRead(customerEmail, Instant.now(clock));
    }

    private static NotificationResponse toResponse(Notification notification) {
        return new NotificationResponse(
                notification.getNotificationReference(),
                notification.getKind(),
                notification.getTargetReference(),
                notification.getDueDate(),
                notification.getTitle(),
                notification.getMessage(),
                notification.getCreatedAt(),
                notification.getReadAt()
        );
    }
}
