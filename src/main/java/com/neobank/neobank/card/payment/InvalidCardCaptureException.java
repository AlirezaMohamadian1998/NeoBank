package com.neobank.neobank.card.payment;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidCardCaptureException extends ApiException {
    public InvalidCardCaptureException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid card capture", message);
    }
}
