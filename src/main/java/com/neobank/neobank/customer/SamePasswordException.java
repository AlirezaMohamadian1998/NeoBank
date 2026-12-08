package com.neobank.neobank.customer;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class SamePasswordException extends ApiException {
    public SamePasswordException(String message) {
        super(HttpStatus.BAD_REQUEST, "Same password", message);
    }
}
