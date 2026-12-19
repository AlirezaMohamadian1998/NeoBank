package com.neobank.neobank.inbox.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "How many unread Notifications the customer has.")
public record UnreadCountResponse(
        @Schema(description = "Number of unread Notifications.", example = "3")
        long unreadCount
) {
}
