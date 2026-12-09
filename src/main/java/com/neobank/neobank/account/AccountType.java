package com.neobank.neobank.account;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = "The kind of Deposit Account:\n- `CURRENT`: a Current Account, for everyday payments, cards and loans; it earns no interest.\n- `SAVINGS`: a Savings Account, which earns Savings Interest and can't fund cards or loans.")
public enum AccountType {
    CURRENT,
    SAVINGS
}
