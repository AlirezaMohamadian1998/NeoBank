package com.neobank.neobank.account;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class UnsupportedAccountStatusException extends ApiException {
    public UnsupportedAccountStatusException(String message) {
        super(HttpStatus.BAD_REQUEST, "Unsupported account status", message);
    }
}
