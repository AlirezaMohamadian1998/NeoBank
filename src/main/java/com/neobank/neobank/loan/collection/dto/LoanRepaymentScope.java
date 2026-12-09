package com.neobank.neobank.loan.collection.dto;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(enumAsRef = true, description = "Which Installments a Repayment pays:\n- `DUE_AND_OVERDUE`: every Installment due today or overdue.\n- `DUE_OVERDUE_AND_CURRENT`: those, plus the next one not yet due.")
public enum LoanRepaymentScope {
    DUE_AND_OVERDUE,
    DUE_OVERDUE_AND_CURRENT
}
