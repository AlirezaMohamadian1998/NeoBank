package com.neobank.neobank.application;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Schema(enumAsRef = true, description = "What an Application asks for:\n"
        + "- `LOAN`: a Loan Application.\n"
        + "- `CREDIT_CARD`: a Credit Card Application.\n"
        + "- `CREDIT_LIMIT_INCREASE`: a Credit Limit Increase.")
@Getter
@RequiredArgsConstructor
public enum ApplicationKind {
    LOAN(LoanApplication.class),
    CREDIT_CARD(CreditCardApplication.class),
    CREDIT_LIMIT_INCREASE(CreditLimitIncrease.class);

    private final Class<? extends Application> entityClass;
}
