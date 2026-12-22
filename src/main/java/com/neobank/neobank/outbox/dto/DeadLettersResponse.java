package com.neobank.neobank.outbox.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "The Dead Letters waiting in Kafka.")
public record DeadLettersResponse(
        @Schema(description = "How many Dead Letters wait in all topics together.", example = "2")
        long totalWaiting,

        @Schema(description = "Every topic, also those without Dead Letters.")
        List<DeadLetterTopicResponse> topics
) {
}
