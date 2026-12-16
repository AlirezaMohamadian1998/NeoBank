package com.neobank.neobank.audit.dto;

import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;

import java.time.Instant;

@Schema(description = "One entry of the Audit Log: something the customer did, or tried to do.")
public record AuditEventResponse(
        @Schema(description = "When it happened.", example = "2026-12-16T09:41:07Z")
        Instant occurredAt,

        @Schema(description = "What happened.")
        AuditEventType eventType,

        @Schema(description = "The kind of record it acted on; null when it acted on none, as for a sign-in with a bearer token.")
        AuditTargetType targetType,

        @Schema(description = "Which record it acted on; null when it acted on none.", example = "40281937465099")
        String targetReference,

        @Schema(type = "object", description = "For a card status, spending limit or Loan repayment account change, what it was "
                + "before and after, as `from` and `to`; null for every other event.",
                example = "{\"from\": {\"perTransactionLimit\": 100.00, \"dailyLimit\": 250.00}, "
                        + "\"to\": {\"perTransactionLimit\": 50.00, \"dailyLimit\": 200.00}}")
        JsonNode details,

        @Schema(description = "The IP address the request came from; null if it came from no request.", example = "203.0.113.42")
        String ip,

        @Schema(description = "The browser or client, cut to 512 characters; null if it sent none.", example = "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
        String userAgent
) {
}
