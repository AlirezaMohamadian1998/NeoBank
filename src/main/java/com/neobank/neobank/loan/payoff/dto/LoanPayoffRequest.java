package com.neobank.neobank.loan.payoff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

// payoffAccountNumber is optional; the loan's repayment account pays when it is missing.
public record LoanPayoffRequest(
        @NotBlank(message = "Quote ID cannot be blank")
        String quoteId,

        @Pattern(regexp = "\\d{14}", message = "Account number must be 14 digits")
        String payoffAccountNumber
) {
}
