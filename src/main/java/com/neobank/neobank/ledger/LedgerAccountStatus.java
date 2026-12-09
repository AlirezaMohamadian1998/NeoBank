package com.neobank.neobank.ledger;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = "Whether money can move:\n- `ACTIVE`: money moves normally.\n- `FROZEN`: no money can leave until the owner unfreezes it; money can still come in.\n- `CLOSED`: closed for good; no money moves.")
public enum LedgerAccountStatus {
    ACTIVE,
    FROZEN,
    CLOSED
}
