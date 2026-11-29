package com.neobank.neobank.loan;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class LoanLimitReachedException extends ApiException {
    public LoanLimitReachedException(String message) {
        super(HttpStatus.CONFLICT, "Loan limit reached", message);
    }
}
