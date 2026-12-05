package com.neobank.neobank.account;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class AccountNotClosableException extends ApiException {
    public AccountNotClosableException(String message) {
        super(HttpStatus.CONFLICT, "Account cannot be closed", message);
    }
}
