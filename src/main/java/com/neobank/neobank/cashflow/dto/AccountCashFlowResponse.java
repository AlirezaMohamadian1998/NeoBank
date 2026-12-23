package com.neobank.neobank.cashflow.dto;

import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "A Deposit Account's balance and monthly money in and out, in its own currency.")
public record AccountCashFlowResponse(
        @Schema(description = "The account's 14-digit number.", example = "40281937465012")
        String accountNumber,

        AccountType accountType,

        LedgerAccountStatus status,

        CurrencyCode currency,

        @Schema(description = "The Ledger balance now.", example = "1250.00")
        BigDecimal balance,

        @Schema(description = "The last 12 calendar months and the current one so far, oldest first. An account opened later starts at its opening month. A month without activity shows 0.00.")
        List<MonthlyCashFlowResponse> months
) {
}
