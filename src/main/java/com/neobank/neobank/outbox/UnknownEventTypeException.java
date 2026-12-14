package com.neobank.neobank.outbox;

// A retry can't make an unknown type known, so the error handler dead-letters it at once instead of blocking the partition
public class UnknownEventTypeException extends RuntimeException {

    public UnknownEventTypeException(String type) {
        super("No handler for event type " + type);
    }
}
