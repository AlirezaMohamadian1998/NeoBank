package com.neobank.neobank.transaction;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(enumAsRef = true, description = "Which way money moves for the account:\n- `CREDIT`: money comes in.\n- `DEBIT`: money goes out.")
public enum EntryDirection {
    CREDIT,
    DEBIT
}
