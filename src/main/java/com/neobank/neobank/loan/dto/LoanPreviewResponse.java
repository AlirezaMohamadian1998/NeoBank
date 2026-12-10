package com.neobank.neobank.loan.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "What a Loan with these values would cost, worked out as applying for it would.")
public record LoanPreviewResponse(
        @Schema(description = "The Loan's currency.")
        CurrencyCode currency,
        @Schema(description = "The amount lent.", example = "12000.00")
        BigDecimal principal,
        @Schema(description = "The number of monthly Installments.", example = "24")
        int termMonths,
        @Schema(description = "The fixed yearly interest rate for the term, as a fraction: 0.1299 is 12.99%.", example = "0.1299")
        BigDecimal annualInterestRate,
        @Schema(description = "Each Installment's amount but the last.", example = "570.47")
        BigDecimal installmentAmount,
        @Schema(description = "The last Installment's amount: it takes the rounding remainder, so it can differ by a few cents.", example = "570.49")
        BigDecimal lastInstallmentAmount,
        @Schema(description = "The interest of all Installments together.", example = "1691.30")
        BigDecimal totalInterest,
        @Schema(description = "The principal plus the total interest: what all Installments add up to, without late fees or penalty interest.", example = "13691.30")
        BigDecimal totalRepayment
) {
}
