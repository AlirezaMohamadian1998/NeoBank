package com.neobank.neobank.outbox.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "The Dead Letters of one topic.")
public record DeadLetterTopicResponse(
        @Schema(description = "The topic the events were first sent to.", example = "neobank.loan")
        String topic,

        @Schema(description = "How many Dead Letters wait.", example = "2")
        long waiting
) {
}
