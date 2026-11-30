package com.neobank.neobank.loan;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class LoanPaidOffException extends ApiException {
    public LoanPaidOffException(String message) {
        super(HttpStatus.CONFLICT, "Loan paid off", message);
    }
}
