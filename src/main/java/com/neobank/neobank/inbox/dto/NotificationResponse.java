package com.neobank.neobank.inbox.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.inbox.NotificationKind;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;

@Schema(description = "One Notification in the customer's inbox.")
public record NotificationResponse(
        @Schema(description = "The Notification's 32-character reference.", example = "3c9e1f7a5b2d4e6f8a0c1b3d5e7f9a2b")
        String notificationReference,

        @Schema(description = "What kind of Notification it is.")
        NotificationKind kind,

        @Schema(description = "Reference of what this Notification is about: a transaction, Authorization, Credit Statement or Loan.",
                example = "9a4b7c1e2d3f4a5b6c7d8e9f0a1b2c3d")
        String targetReference,

        @Schema(description = "For Payment Reminders and Failed Collections, the due date it refers to; left out for every other Notification.",
                example = "2026-03-15")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        LocalDate dueDate,

        @Schema(description = "Short heading shown in the inbox.", example = "Incoming Transfer")
        String title,

        @Schema(description = "Full text of the Notification, rendered once when it was created.",
                example = "Grace Hopper sent you 250.00 EUR.")
        String message,

        @Schema(description = "When the Notification was created.", example = "2026-03-10T14:22:00Z")
        Instant createdAt,

        @Schema(description = "When the customer read the Notification; left out until read.", example = "2026-03-10T14:30:00Z")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Instant readAt
) {
}
