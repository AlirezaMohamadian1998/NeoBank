package com.neobank.neobank.loan.collection;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class NothingToRepayException extends ApiException {
    public NothingToRepayException(String message) {
        super(HttpStatus.CONFLICT, "Nothing to repay", message);
    }
}
