package com.neobank.neobank.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

@Schema(description = "What the Admin grants. Send no body to approve a Loan Application.")
public record ApplicationApprovalRequest(
        @Schema(description = "The Credit Limit to give the credit account, in its currency, with at most 2 decimals. Required for a "
                + "Credit Card Application and a Credit Limit Increase; left out for a Loan Application.", example = "5000.00")
        @Positive(message = "Credit limit must be a positive number")
        @Digits(integer = 17, fraction = 2, message = "Credit limit must be a valid decimal number")
        BigDecimal creditLimit
) {
}
