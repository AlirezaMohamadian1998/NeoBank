package com.neobank.neobank.outbox.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "The events waiting to be sent to Kafka.")
public record OutboxStatusResponse(
        @Schema(description = "How many events wait to be sent. A few are normal, because they are sent every half second.", example = "0")
        long pendingEvents,

        @Schema(description = "When the oldest waiting event was recorded; left out when none wait. One older than a minute or so "
                + "means events aren't going out.", example = "2026-03-10T14:22:00Z")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Instant oldestPendingAt
) {
}
