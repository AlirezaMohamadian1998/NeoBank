package com.neobank.neobank.credithistory.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "A customer's Credit History: every Loan and credit account they have had, newest first, with counts of how each was paid.")
public record CreditHistoryResponse(
        List<LoanCreditHistoryResponse> loans,

        List<CreditAccountCreditHistoryResponse> creditAccounts
) {
}
