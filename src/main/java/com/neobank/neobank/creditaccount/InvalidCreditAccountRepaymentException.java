package com.neobank.neobank.creditaccount;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidCreditAccountRepaymentException extends ApiException {
    public InvalidCreditAccountRepaymentException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid credit account repayment", message);
    }
}
