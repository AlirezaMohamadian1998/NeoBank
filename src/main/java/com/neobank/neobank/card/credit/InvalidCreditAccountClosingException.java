package com.neobank.neobank.card.credit;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidCreditAccountClosingException extends ApiException {
    public InvalidCreditAccountClosingException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid credit card closing", message);
    }
}
