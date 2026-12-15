package com.neobank.neobank.customer;

import com.neobank.neobank.auth.TooManyRequestsException;

public class TooManyPasswordAttemptsException extends TooManyRequestsException {
    public TooManyPasswordAttemptsException(String message, long retryAfterSeconds) {
        super("Too many password attempts", message, retryAfterSeconds);
    }
}
