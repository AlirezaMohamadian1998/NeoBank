package com.neobank.neobank.application;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class ApplicationNotPendingException extends ApiException {
    public ApplicationNotPendingException(String message) {
        super(HttpStatus.CONFLICT, "Application not pending", message);
    }
}
