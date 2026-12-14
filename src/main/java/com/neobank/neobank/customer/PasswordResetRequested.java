package com.neobank.neobank.customer;

// A Reset Link was asked for this email; the consumer sends it only if the email belongs to a customer
public record PasswordResetRequested(String email) {
    public static final String TYPE = "PasswordResetRequested";

    public static final int VERSION = 1;
}
