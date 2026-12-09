package com.neobank.neobank.loan.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

@Schema(description = "A Loan application.")
public record LoanApplicationRequest(
        @Schema(description = "The amount to borrow, in the accounts' currency, with at most 2 decimals; within the bank's range for the currency.", example = "12000.00")
        @NotNull(message = "Principal cannot be null")
        @Positive(message = "Principal must be a positive number")
        @Digits(integer = 17, fraction = 2, message = "Principal must be a valid decimal number")
        BigDecimal principal,

        @Schema(description = "The number of monthly Installments.", example = "24")
        @NotNull(message = "Term cannot be null")
        @Positive(message = "Term must be a positive number of months")
        Integer termMonths,

        @Schema(description = "The 14-digit number of the customer's Current Account that receives the Loan.", example = "40281937465012")
        @NotNull(message = "Disbursement account number cannot be null")
        @Pattern(regexp = "\\d{14}", message = "Account number must be 14 digits")
        String disbursementAccountNumber,

        @Schema(description = "The 14-digit number of the customer's Current Account that Installments are collected from; same currency as the disbursement account.", example = "40281937465012")
        @NotNull(message = "Repayment account number cannot be null")
        @Pattern(regexp = "\\d{14}", message = "Account number must be 14 digits")
        String repaymentAccountNumber
) {
}
