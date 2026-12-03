package com.neobank.neobank.card.payment;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class CardAuthorizationNotFoundException extends ApiException {
    public CardAuthorizationNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "Card authorization not found", message);
    }
}
