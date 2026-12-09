package com.neobank.neobank.card.debit;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidFundingAccountException extends ApiException {
    public InvalidFundingAccountException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid funding account", message);
    }
}
