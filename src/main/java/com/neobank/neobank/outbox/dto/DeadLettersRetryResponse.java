package com.neobank.neobank.outbox.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "The result of retrying the Dead Letters.")
public record DeadLettersRetryResponse(
        @Schema(description = "How many events were sent again. It can be lower than the Dead Letters counted before, because an event "
                + "that two consumers gave up on is sent once.", example = "2")
        int retriedEvents
) {
}
