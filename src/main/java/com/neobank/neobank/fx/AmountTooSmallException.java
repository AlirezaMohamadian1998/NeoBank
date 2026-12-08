package com.neobank.neobank.fx;

import com.neobank.neobank.shared.exception.ApiException;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.springframework.http.HttpStatus;

public class AmountTooSmallException extends ApiException {
    public AmountTooSmallException(CurrencyCode currency) {
        super(HttpStatus.BAD_REQUEST, "Amount too small", "The converted amount is too small to represent in " + currency);
    }
}
