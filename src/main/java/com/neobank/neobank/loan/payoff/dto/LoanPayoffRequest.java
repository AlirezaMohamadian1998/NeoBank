package com.neobank.neobank.loan.payoff.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

// payoffAccountNumber is optional; the loan's repayment account pays when it is missing.
@Schema(description = "Pays off a Loan.")
public record LoanPayoffRequest(
        @Schema(description = "The `quoteId` of a Payoff Quote from today, made since the Loan last changed.", example = "6b1d9e2f-0a3c-4e5b-9d7f-1a2b3c4d5e6f")
        @NotBlank(message = "Quote ID cannot be blank")
        String quoteId,

        @Schema(description = "The 14-digit number of the customer's Current Account to pay from, in the Loan's currency. Leave out to use the repayment account.", example = "40281937465012")
        @Pattern(regexp = "\\d{14}", message = "Account number must be 14 digits")
        String payoffAccountNumber
) {
}
