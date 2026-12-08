package com.neobank.neobank.customer;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class IncorrectCurrentPasswordException extends ApiException {
    public IncorrectCurrentPasswordException(String message) {
        super(HttpStatus.BAD_REQUEST, "Incorrect current password", message);
    }
}
