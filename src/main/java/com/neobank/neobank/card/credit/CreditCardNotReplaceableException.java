package com.neobank.neobank.card.credit;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class CreditCardNotReplaceableException extends ApiException {
    public CreditCardNotReplaceableException(String message) {
        super(HttpStatus.CONFLICT, "Credit card not replaceable", message);
    }
}
