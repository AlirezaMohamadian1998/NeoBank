package com.neobank.neobank.creditaccount;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class CreditAccountHasHoldsException extends ApiException {
    public CreditAccountHasHoldsException(String message) {
        super(HttpStatus.CONFLICT, "Credit account has holds", message);
    }
}
