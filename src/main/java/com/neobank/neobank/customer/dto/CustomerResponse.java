package com.neobank.neobank.customer.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "A customer's profile.")
public record CustomerResponse(
        @Schema(description = "The customer's email, in lower case.", example = "jane@example.com")
        String email,

        @Schema(description = "The customer's full name.", example = "Jane Doe")
        String fullName,

        @Schema(description = "When the customer finished Signup.", example = "2026-12-09T08:15:30Z")
        Instant createdAt
) {
}
