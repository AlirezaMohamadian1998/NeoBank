package com.neobank.neobank.loan;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidRepaymentAccountException extends ApiException {
    public InvalidRepaymentAccountException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid repayment account", message);
    }
}
