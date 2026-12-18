package com.neobank.neobank.application;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class ApplicationNotFoundException extends ApiException {
    public ApplicationNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "Application not found", message);
    }
}
