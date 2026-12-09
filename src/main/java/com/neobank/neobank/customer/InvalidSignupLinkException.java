package com.neobank.neobank.customer;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidSignupLinkException extends ApiException {
    public InvalidSignupLinkException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid signup link", message);
    }
}
