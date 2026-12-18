package com.neobank.neobank.application;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class ApplicationAlreadyPendingException extends ApiException {
    public ApplicationAlreadyPendingException(String message) {
        super(HttpStatus.CONFLICT, "Application already pending", message);
    }
}
