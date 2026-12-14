package com.neobank.neobank.customer;

// A signup was started for this email; the consumer decides whether it gets a Signup Link or a warning
public record SignupRequested(String email) {
    public static final String TYPE = "SignupRequested";

    public static final int VERSION = 1;
}
