package com.neobank.neobank.application;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidApplicationApprovalException extends ApiException {
    public InvalidApplicationApprovalException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid application approval", message);
    }
}
