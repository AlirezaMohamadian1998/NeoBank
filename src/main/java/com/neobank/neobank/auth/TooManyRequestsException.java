package com.neobank.neobank.auth;

import com.neobank.neobank.shared.exception.ApiException;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class TooManyRequestsException extends ApiException {

    private final long retryAfterSeconds;

    public TooManyRequestsException(long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "Too many requests", "Too many requests from this address, try again later");
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
