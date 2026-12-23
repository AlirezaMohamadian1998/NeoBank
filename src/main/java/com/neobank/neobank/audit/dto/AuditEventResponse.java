package com.neobank.neobank.audit.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;

import java.time.Instant;

@Schema(description = "One entry of the Audit Log: something a customer or an Admin did, or tried to do.")
public record AuditEventResponse(
        @Schema(description = "When it happened.", example = "2026-12-16T09:41:07Z")
        Instant occurredAt,

        @Schema(description = "What happened.")
        AuditEventType eventType,

        @Schema(description = "The kind of record it acted on; null when it acted on none, as for a sign-in with a bearer token.")
        AuditTargetType targetType,

        @Schema(description = "Which record it acted on; null when it acted on none.", example = "40281937465099")
        String targetReference,

        @Schema(types = "object", description = "For a card status, spending limit or Loan repayment account change, what it was "
                + "before and after, as `from` and `to`. For an Admin's view or search, what it was about, such as the filters used. "
                + "Null for every other event.",
                example = "{\"from\": {\"perTransactionLimit\": 100.00, \"dailyLimit\": 250.00}, "
                        + "\"to\": {\"perTransactionLimit\": 50.00, \"dailyLimit\": 200.00}}")
        JsonNode details,

        @Schema(description = "The IP address the request came from; null if it came from no request.", example = "203.0.113.42")
        String ip,

        @Schema(description = "The browser or client, cut to 512 characters; null if it sent none.", example = "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
        String userAgent,

        @Schema(description = "Admins only: the customer who did it; left out for an Admin's event.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String customerReference,

        @Schema(description = "Admins only: the Admin who did it; left out for a customer's event.", example = "admin@neobank.test")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String adminEmail,

        @Schema(description = "Admins only: the customer an Admin's view or search was about; left out when there was none.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String subjectCustomerReference
) {
}
