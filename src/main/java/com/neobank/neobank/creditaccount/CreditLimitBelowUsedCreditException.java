package com.neobank.neobank.creditaccount;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class CreditLimitBelowUsedCreditException extends ApiException {
    public CreditLimitBelowUsedCreditException(String message) {
        super(HttpStatus.CONFLICT, "Credit limit below used credit", message);
    }
}
