package com.neobank.neobank.auth;

import com.neobank.neobank.shared.exception.ApiException;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class TooManyRequestsException extends ApiException {

    private final long retryAfterSeconds;

    public TooManyRequestsException(long retryAfterSeconds) {
        this("Too many requests", "Too many requests from this address, try again later", retryAfterSeconds);
    }

    protected TooManyRequestsException(String title, String message, long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, title, message);
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
