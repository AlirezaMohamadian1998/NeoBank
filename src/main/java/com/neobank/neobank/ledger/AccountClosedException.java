package com.neobank.neobank.ledger;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class AccountClosedException extends ApiException {
    public AccountClosedException(String message) {
        super(HttpStatus.CONFLICT, "Account closed", message);
    }
}
