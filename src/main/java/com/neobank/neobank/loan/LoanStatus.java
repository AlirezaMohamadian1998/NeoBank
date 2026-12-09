package com.neobank.neobank.loan;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(enumAsRef = true, description = "Where a Loan is:\n- `ACTIVE`: being paid back.\n- `PAID_OFF`: fully paid, by its last Installment or a Payoff.")
public enum LoanStatus {
    ACTIVE,
    PAID_OFF
}
