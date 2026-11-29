package com.neobank.neobank.loan.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record LoanApplicationRequest(
        @NotNull(message = "Principal cannot be null")
        @Positive(message = "Principal must be a positive number")
        @Digits(integer = 17, fraction = 2, message = "Principal must be a valid decimal number")
        BigDecimal principal,

        @NotNull(message = "Term cannot be null")
        @Positive(message = "Term must be a positive number of months")
        Integer termMonths,

        @NotNull(message = "Disbursement account number cannot be null")
        @Pattern(regexp = "\\d{14}", message = "Account number must be 14 digits")
        String disbursementAccountNumber,

        @NotNull(message = "Repayment account number cannot be null")
        @Pattern(regexp = "\\d{14}", message = "Account number must be 14 digits")
        String repaymentAccountNumber
) {
}
