package com.neobank.neobank.auth;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidResetLinkException extends ApiException {
    public InvalidResetLinkException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid reset link", message);
    }
}
