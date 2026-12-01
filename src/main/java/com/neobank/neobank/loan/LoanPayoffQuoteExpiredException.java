package com.neobank.neobank.loan;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class LoanPayoffQuoteExpiredException extends ApiException {
    public LoanPayoffQuoteExpiredException(String message) {
        super(HttpStatus.CONFLICT, "Payoff quote expired", message);
    }
}
