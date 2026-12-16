package com.neobank.neobank.audit;

public enum AuditEventType {
    SIGN_IN,
    SIGN_OUT,
    SIGN_IN_FAILED,
    LOGIN_LOCKOUT_STARTED,
    PASSWORD_CHANGED,
    PASSWORD_RESET,
    SESSION_REVOKED
}
