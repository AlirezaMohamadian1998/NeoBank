package com.neobank.neobank.creditaccount;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class CreditAccountNotFoundException extends ApiException {
    public CreditAccountNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "Credit account not found", message);
    }
}
