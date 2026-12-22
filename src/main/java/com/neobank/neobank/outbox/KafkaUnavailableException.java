package com.neobank.neobank.outbox;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class KafkaUnavailableException extends ApiException {
    public KafkaUnavailableException(String message, Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "Kafka unavailable", message, cause);
    }
}
