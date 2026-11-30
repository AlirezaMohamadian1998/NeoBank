package com.neobank.neobank.loan;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class LoanNotFoundException extends ApiException {
    public LoanNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "Loan not found", message);
    }
}
