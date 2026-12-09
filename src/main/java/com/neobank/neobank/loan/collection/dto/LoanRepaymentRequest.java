package com.neobank.neobank.loan.collection.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "A Repayment of a Loan's Installments.")
public record LoanRepaymentRequest(
        @Schema(description = "Which Installments to pay.")
        @NotNull(message = "Scope cannot be null")
        LoanRepaymentScope scope
) {
}
