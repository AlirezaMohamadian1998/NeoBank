package com.neobank.neobank.creditaccount;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidCreditLimitReductionException extends ApiException {
    public InvalidCreditLimitReductionException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid credit limit reduction", message);
    }
}
