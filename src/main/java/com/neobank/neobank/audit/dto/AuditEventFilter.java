package com.neobank.neobank.audit.dto;

import com.neobank.neobank.audit.AuditEventType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;

public record AuditEventFilter(
        @Schema(description = "Only events by this customer, and Admin views and searches about them.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
        @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters")
        String customerReference,

        @Schema(description = "Only events by the Admin with this email.", example = "admin@neobank.test")
        String adminEmail,

        @Schema(description = "Only events of this type.")
        AuditEventType eventType,

        @Schema(description = "Only events at or after this time; not in the future.", example = "2026-11-01T00:00:00Z")
        @PastOrPresent
        Instant dateFrom,

        @Schema(description = "Only events before this time; not in the future.", example = "2026-12-01T00:00:00Z")
        @PastOrPresent
        Instant dateTo
) {
    @AssertTrue(message = "dateFrom must be before or equal to dateTo")
    public boolean isDateRangeValid() {
        return dateFrom == null || dateTo == null || !dateFrom.isAfter(dateTo);
    }
}
