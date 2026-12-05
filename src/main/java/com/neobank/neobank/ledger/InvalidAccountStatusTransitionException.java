package com.neobank.neobank.ledger;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidAccountStatusTransitionException extends ApiException {
    public InvalidAccountStatusTransitionException(String message) {
        super(HttpStatus.CONFLICT, "Invalid account status transition", message);
    }
}
