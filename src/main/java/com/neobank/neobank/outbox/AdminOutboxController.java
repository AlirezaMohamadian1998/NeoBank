package com.neobank.neobank.outbox;

import com.neobank.neobank.outbox.dto.DeadLettersResponse;
import com.neobank.neobank.outbox.dto.DeadLettersRetryResponse;
import com.neobank.neobank.outbox.dto.OutboxStatusResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "Admin operations")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminOutboxController {

    private final AdminOutboxService adminOutboxService;

    private final DeadLetterService deadLetterService;

    @Operation(
            summary = "Show the events waiting to be sent",
            description = "How many events wait in the outbox for Kafka, and since when. It's read from the database, so it also works while Kafka is down."
    )
    @ApiResponse(responseCode = "200", description = "The waiting events.")
    @GetMapping("/outbox")
    public ResponseEntity<OutboxStatusResponse> getOutboxStatus() {
        return ResponseEntity.ok(adminOutboxService.getOutboxStatus());
    }

    @Operation(
            summary = "Count the Dead Letters",
            description = "How many events wait as Dead Letters, per topic. A Dead Letter is an event a consumer gave up on, such as an email "
                    + "that couldn't be sent after several tries. Kafka deletes it after about 14 days."
    )
    @ApiResponse(responseCode = "200", description = "The counts.")
    @ApiResponse(responseCode = "503", description = "Kafka didn't answer.")
    @GetMapping("/dead-letters")
    public ResponseEntity<DeadLettersResponse> getDeadLetters() {
        return ResponseEntity.ok(deadLetterService.getDeadLetters());
    }

    @Operation(
            summary = "Retry the Dead Letters",
            description = "Sends every Dead Letter back to its consumers and removes it from the Dead Letters. "
                    + "Fix the cause first: an event that fails again becomes a Dead Letter again, after up to 7 seconds of retries. "
                    + "Consumers skip what they have already handled, so nothing is done twice. Recorded in the Audit Log."
    )
    @ApiResponse(responseCode = "200", description = "The events were sent again; also when there were none.")
    @ApiResponse(responseCode = "503", description = "Kafka didn't answer or didn't take every event. The Dead Letters are kept, so retry later.")
    @PostMapping("/dead-letters/retry")
    public ResponseEntity<DeadLettersRetryResponse> retryDeadLetters(Principal principal) {
        return ResponseEntity.ok(deadLetterService.retryDeadLetters(principal.getName()));
    }
}
