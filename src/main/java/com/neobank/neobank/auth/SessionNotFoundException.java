package com.neobank.neobank.auth;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class SessionNotFoundException extends ApiException {
    public SessionNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "Session not found", message);
    }
}
