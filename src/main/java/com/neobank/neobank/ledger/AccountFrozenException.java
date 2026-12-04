package com.neobank.neobank.ledger;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class AccountFrozenException extends ApiException {
    public AccountFrozenException() {
        super(HttpStatus.CONFLICT, "Account frozen", "Account is frozen");
    }
}
