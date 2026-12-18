package com.neobank.neobank.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "What a Loan Application asks for.")
public record LoanApplicationDetails(
        @Schema(description = "The Loan's currency: that of its accounts.")
        CurrencyCode currency,
        @Schema(description = "The amount to borrow.", example = "12000.00")
        BigDecimal principal,
        @Schema(description = "The number of monthly Installments.", example = "24")
        int termMonths,
        @Schema(description = "The fixed yearly interest rate when applying, as a fraction: 0.1299 is 12.99%. The Loan gets this rate "
                + "on Approval, even if the bank's rates change before then.", example = "0.1299")
        BigDecimal annualInterestRate,
        @Schema(description = "The 14-digit number of the Current Account the Loan is paid into on Approval.", example = "40281937465012")
        String disbursementAccountNumber,
        @Schema(description = "The 14-digit number of the Current Account Installments will be collected from.", example = "40281937465012")
        String repaymentAccountNumber,
        @Schema(description = "The reference of the Loan paid out on Approval; left out until then.", example = "8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String loanReference
) {
}
