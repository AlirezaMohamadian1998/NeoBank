package com.neobank.neobank.outbox;

// A retry can't make an unknown version understood, so the error handler dead-letters it at once instead of blocking the partition
public class UnknownEventVersionException extends RuntimeException {

    public UnknownEventVersionException(String type, String version) {
        super("Unsupported version " + version + " for event type " + type);
    }
}
