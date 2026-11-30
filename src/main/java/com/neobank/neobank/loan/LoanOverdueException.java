package com.neobank.neobank.loan;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class LoanOverdueException extends ApiException {
    public LoanOverdueException(String message) {
        super(HttpStatus.CONFLICT, "Loan overdue", message);
    }
}
