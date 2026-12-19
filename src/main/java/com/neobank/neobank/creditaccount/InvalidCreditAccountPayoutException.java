package com.neobank.neobank.creditaccount;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidCreditAccountPayoutException extends ApiException {
    public InvalidCreditAccountPayoutException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid credit account payout", message);
    }
}
