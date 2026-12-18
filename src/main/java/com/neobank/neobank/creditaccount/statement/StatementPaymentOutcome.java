package com.neobank.neobank.creditaccount.statement;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = "How a credit card statement was paid, counting Repayments and refunds from its statement date "
        + "through its due date:\n"
        + "- `PAID_IN_FULL`: the closing balance was paid, or nothing was owed; shown as soon as it is, even before the due date.\n"
        + "- `OPEN`: not paid in full yet, and the due date hasn't passed.\n"
        + "- `PARTIALLY_PAID`: at least the minimum payment, but not the closing balance.\n"
        + "- `MISSED`: less than the minimum payment.")
public enum StatementPaymentOutcome {
    PAID_IN_FULL,
    OPEN,
    PARTIALLY_PAID,
    MISSED
}
