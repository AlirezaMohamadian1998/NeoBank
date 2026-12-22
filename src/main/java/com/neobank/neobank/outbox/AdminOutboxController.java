package com.neobank.neobank.outbox;

import com.neobank.neobank.outbox.dto.DeadLettersResponse;
import com.neobank.neobank.outbox.dto.OutboxStatusResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin operations")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminOutboxController {

    private final AdminOutboxService adminOutboxService;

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
        return ResponseEntity.ok(adminOutboxService.getDeadLetters());
    }
}
