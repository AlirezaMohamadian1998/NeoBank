package com.neobank.neobank.admin.dto;

import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "One of the bank's own accounts. There is one per purpose and currency.")
public record InternalAccountResponse(
        @Schema(description = "What the account is for.")
        InternalAccountPurpose purpose,

        @Schema(description = "The account's currency.")
        CurrencyCode currency,

        @Schema(description = "The balance from the postings projected so far; it can trail the newest postings by a few seconds.", example = "10250.00")
        BigDecimal projectedBalance
) {
}
