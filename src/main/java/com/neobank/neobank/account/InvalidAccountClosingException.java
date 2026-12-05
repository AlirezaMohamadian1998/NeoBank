package com.neobank.neobank.account;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidAccountClosingException extends ApiException {
    public InvalidAccountClosingException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid account closing", message);
    }
}
