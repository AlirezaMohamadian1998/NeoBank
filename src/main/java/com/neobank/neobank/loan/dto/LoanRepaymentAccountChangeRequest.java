package com.neobank.neobank.loan.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

@Schema(description = "Changes a Loan's repayment account.")
public record LoanRepaymentAccountChangeRequest(
        @Schema(description = "The 14-digit number of the customer's Current Account in the Loan's currency.", example = "40281937465012")
        @NotNull(message = "Account number cannot be null")
        @Pattern(regexp = "\\d{14}", message = "Account number must be 14 digits")
        String accountNumber
) {
}
