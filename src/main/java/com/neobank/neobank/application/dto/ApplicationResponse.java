package com.neobank.neobank.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.application.ApplicationKind;
import com.neobank.neobank.application.ApplicationStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "An Application for credit. Exactly one of `loan`, `creditCard` and `creditLimitIncrease` is present, "
        + "matching `kind`.")
public record ApplicationResponse(
        @Schema(description = "The Application's reference.", example = "3c9e1f7a5b2d4e6f8a0c1b3d5e7f9a2b")
        String applicationReference,
        @Schema(description = "What the Application asks for.")
        ApplicationKind kind,
        @Schema(description = "Where the Application stands.")
        ApplicationStatus status,
        @Schema(description = "When the customer applied.", example = "2026-03-01T10:00:00Z")
        Instant submittedAt,
        @Schema(description = "When the Application expires if nobody has decided it by then.", example = "2026-03-31T10:00:00Z")
        Instant expiresAt,
        @Schema(description = "When it was approved, declined or cancelled; left out while pending or once expired.", example = "2026-03-02T09:00:00Z")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Instant decidedAt,
        @Schema(description = "Why it was declined; left out unless `DECLINED`.", example = "The account chosen for the payout has been closed.")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String declineReason,
        @Schema(description = "What a Loan Application asks for; only for `LOAN`.")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        LoanApplicationDetails loan,
        @Schema(description = "What a Credit Card Application asks for; only for `CREDIT_CARD`.")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        CreditCardApplicationDetails creditCard,
        @Schema(description = "What a Credit Limit Increase asks for; only for `CREDIT_LIMIT_INCREASE`.")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        CreditLimitIncreaseDetails creditLimitIncrease
) {
}
