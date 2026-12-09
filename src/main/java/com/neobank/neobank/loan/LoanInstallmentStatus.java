package com.neobank.neobank.loan;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(enumAsRef = true, description = "Where an Installment is:\n- `SCHEDULED`: not due yet.\n- `DUE`: due today; the Collection takes it.\n- `OVERDUE`: past its due date and not fully paid; it runs up penalty interest, then a Late Fee.\n- `PAID`: paid, by a Collection, a Repayment or a Payoff.")
public enum LoanInstallmentStatus {
    SCHEDULED,
    DUE,
    OVERDUE,
    PAID
}
