package com.neobank.neobank.loan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record LoanRepaymentAccountChangeRequest(
        @NotNull(message = "Account number cannot be null")
        @Pattern(regexp = "\\d{14}", message = "Account number must be 14 digits")
        String accountNumber
) {
}
