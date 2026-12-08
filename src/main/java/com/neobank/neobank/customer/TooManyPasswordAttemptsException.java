package com.neobank.neobank.customer;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class TooManyPasswordAttemptsException extends ApiException {
    public TooManyPasswordAttemptsException(String message) {
        super(HttpStatus.TOO_MANY_REQUESTS, "Too many password attempts", message);
    }
}
