package com.neobank.neobank.admin.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "A customer, as an Admin sees it.")
public record AdminCustomerResponse(
        @Schema(description = "The customer's 32-character reference, for the other Admin customer endpoints.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
        String customerReference,

        @Schema(description = "The customer's email, in lower case.", example = "jane@example.com")
        String email,

        @Schema(description = "The customer's full name.", example = "Jane Doe")
        String fullName,

        @Schema(description = "When the customer finished Signup.", example = "2026-12-09T08:15:30Z")
        Instant createdAt
) {
}
