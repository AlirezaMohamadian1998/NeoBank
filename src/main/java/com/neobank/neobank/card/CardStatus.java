package com.neobank.neobank.card;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(enumAsRef = true, description = "Where a card is in its life:\n- `INACTIVE`: issued, not yet activated; it can't pay.\n- `ACTIVE`: it can pay.\n- `FROZEN`: Frozen by the owner; it can't pay until it is set `ACTIVE` again.\n- `BLOCKED`: Blocked for good, after it was lost or stolen; it can only be closed.\n- `CLOSED`: closed for good.")
public enum CardStatus {
    INACTIVE,
    ACTIVE,
    FROZEN,
    CLOSED,
    BLOCKED
}
