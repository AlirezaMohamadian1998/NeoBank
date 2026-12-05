package com.neobank.neobank.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record AccountClosingRequest(
        @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
        @NotBlank(message = "Payout account number cannot be blank")
        String payoutAccountNumber,

        @Pattern(regexp = "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$",
                message = "Lock ID must be a valid UUID format"
        )
        String lockId
) {
}
