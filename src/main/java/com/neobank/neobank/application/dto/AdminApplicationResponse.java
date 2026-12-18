package com.neobank.neobank.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "An Application as an Admin sees it: what the customer sees, plus who applied and who decided it.")
public record AdminApplicationResponse(
        @JsonUnwrapped
        ApplicationResponse application,

        @Schema(description = "The 32-character reference of the customer who applied, for the Admin customer endpoints.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
        String customerReference,

        @Schema(description = "The email of the Admin who approved or declined it; left out unless `APPROVED` or `DECLINED`.", example = "admin@neobank.test")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String decidedBy,

        @Schema(description = "Whether the bank declined it on its own, because a check failed at Approval; left out unless `DECLINED`.", example = "false")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean declinedAutomatically,

        @Schema(description = "The bank's default Credit Limit for the currency, as a starting point for the Admin; only for `CREDIT_CARD`.", example = "5000.00")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal suggestedCreditLimit
) {
}
