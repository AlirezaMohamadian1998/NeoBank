package com.neobank.neobank.transaction.detail;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class TransactionNotFoundException extends ApiException {
    public TransactionNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "Transaction not found", message);
    }
}
