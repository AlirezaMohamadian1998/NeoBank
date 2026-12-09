package com.neobank.neobank.transaction;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(enumAsRef = true, description = "Where a transaction is:\n- `PENDING`: being posted; responses never show it.\n- `COMPLETED`: posted.\n- `REVERSED`: not used today.\n- `REFUNDED`: a Purchase that was refunded.")
public enum TransactionStatus {
    PENDING,
    COMPLETED,
    REVERSED,
    REFUNDED
}
