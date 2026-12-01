package com.neobank.neobank.loan.collection.dto;

import jakarta.validation.constraints.NotNull;

public record LoanRepaymentRequest(
        @NotNull(message = "Scope cannot be null")
        LoanRepaymentScope scope
) {
}
