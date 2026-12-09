package com.neobank.neobank.card.payment;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(enumAsRef = true, description = "Where an Authorization is in its life:\n- `AUTHORIZED`: approved; its Hold reserves the amount until the merchant captures or releases it.\n- `CAPTURED`: the merchant claimed it; it is now a Purchase.\n- `RELEASED`: the merchant dropped it; its Hold is gone.\n- `EXPIRED`: neither captured nor released in time; its Hold is gone.")
public enum CardAuthorizationStatus {
    AUTHORIZED,
    CAPTURED,
    RELEASED,
    EXPIRED
}
