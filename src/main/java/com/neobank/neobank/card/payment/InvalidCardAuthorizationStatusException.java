package com.neobank.neobank.card.payment;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidCardAuthorizationStatusException extends ApiException {
    public InvalidCardAuthorizationStatusException(String message) {
        super(HttpStatus.CONFLICT, "Invalid card authorization status", message);
    }
}
