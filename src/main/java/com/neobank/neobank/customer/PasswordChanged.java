package com.neobank.neobank.customer;

// A customer's password was changed or reset, so they get told
public record PasswordChanged(String email) {
    public static final String TYPE = "PasswordChanged";

    public static final int VERSION = 1;
}
