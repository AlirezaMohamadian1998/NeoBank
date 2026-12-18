package com.neobank.neobank.inbox;

import com.neobank.neobank.shared.reference.ReferenceGenerator;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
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
            String reference,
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

        if (reference == null || reference.isBlank()) {
            throw new IllegalArgumentException("Reference cannot be blank");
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
                reference,
                dueDate,
                title,
                message,
                Instant.now(clock)
        ) > 0;
    }
}
