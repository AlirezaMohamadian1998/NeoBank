package com.neobank.neobank.application;

// A declined Application, by an Admin or by the bank on its own, with everything its email needs
public record ApplicationDeclined(
        String applicationReference,
        String recipientEmail,
        ApplicationKind kind,
        String reason
) {
    public static final String TYPE = "ApplicationDeclined";

    public static final int VERSION = 1;
}
