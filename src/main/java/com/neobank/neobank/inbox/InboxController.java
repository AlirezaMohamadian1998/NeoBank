package com.neobank.neobank.inbox;

import com.neobank.neobank.inbox.dto.NotificationResponse;
import com.neobank.neobank.inbox.dto.UnreadCountResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "Inbox")
@RestController
@RequestMapping("/api/customers/me/notifications")
@RequiredArgsConstructor
public class InboxController {

    private final InboxService inboxService;

    @Operation(
            summary = "List the customer's Notifications",
            description = "A page of the signed-in customer's Notifications, newest first, 20 per page unless `size` says otherwise; "
                    + "a `sort` parameter is ignored. Pass `unread=true` to list only unread Notifications."
    )
    @ApiResponse(responseCode = "200", description = "A page of Notifications.")
    @GetMapping
    public ResponseEntity<PagedModel<NotificationResponse>> getNotifications(
            Principal principal,

            @Parameter(description = "When `true`, returns only unread Notifications.")
            @RequestParam(defaultValue = "false")
            boolean unread,

            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(inboxService.getNotifications(principal.getName(), unread, pageable)));
    }

    @Operation(
            summary = "Count unread Notifications",
            description = "How many unread Notifications the signed-in customer currently has."
    )
    @ApiResponse(responseCode = "200", description = "The unread count.")
    @GetMapping("/unread-count")
    public ResponseEntity<UnreadCountResponse> getUnreadCount(Principal principal) {
        return ResponseEntity.ok(inboxService.getUnreadCount(principal.getName()));
    }

    @Operation(
            summary = "Mark a Notification as read",
            description = "Sets `readAt` on one of the signed-in customer's Notifications. "
                    + "Marking a Notification that is already read changes nothing and keeps its original `readAt`."
    )
    @ApiResponse(responseCode = "200", description = "The Notification, marked read.")
    @ApiResponse(responseCode = "400", description = "The Notification reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no Notification with this reference.")
    @PostMapping("/{notificationReference}/read")
    public ResponseEntity<NotificationResponse> markRead(
            @Parameter(description = "The Notification's 32-character reference.", example = "3c9e1f7a5b2d4e6f8a0c1b3d5e7f9a2b")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Notification reference must be 32 hexadecimal characters")
            String notificationReference,
            Principal principal
    ) {
        return ResponseEntity.ok(inboxService.markRead(notificationReference, principal.getName()));
    }

    @Operation(
            summary = "Mark all Notifications as read",
            description = "Sets `readAt` on every unread Notification belonging to the signed-in customer. "
                    + "Notifications that are already read keep their original `readAt`."
    )
    @ApiResponse(responseCode = "200", description = "All unread Notifications marked read.")
    @PostMapping("/read-all")
    public ResponseEntity<Void> markAllRead(Principal principal) {
        inboxService.markAllRead(principal.getName());
        return ResponseEntity.ok().build();
    }
}
