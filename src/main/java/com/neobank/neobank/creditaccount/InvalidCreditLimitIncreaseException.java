package com.neobank.neobank.creditaccount;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidCreditLimitIncreaseException extends ApiException {
    public InvalidCreditLimitIncreaseException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid credit limit increase", message);
    }
}
