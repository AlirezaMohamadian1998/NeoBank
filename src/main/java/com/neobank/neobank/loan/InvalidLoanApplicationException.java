package com.neobank.neobank.loan;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidLoanApplicationException extends ApiException {
    public InvalidLoanApplicationException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid loan application", message);
    }
}
