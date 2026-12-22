package com.neobank.neobank.audit;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = "What happened:\n"
        + "- `SIGN_IN`: signed in, with a session or a bearer token.\n"
        + "- `SIGN_OUT`: signed out of a session.\n"
        + "- `SIGN_IN_FAILED`: a sign-in with a wrong password.\n"
        + "- `LOGIN_LOCKOUT_STARTED`: too many wrong passwords; sign-in is refused for a while.\n"
        + "- `PASSWORD_CHANGED`: the password was changed.\n"
        + "- `PASSWORD_RESET`: the password was reset with a Reset Link.\n"
        + "- `SESSION_REVOKED`: a session was ended from the sessions list, or by a password change or reset.\n"
        + "- `ACCOUNT_FROZEN`, `ACCOUNT_UNFROZEN`, `ACCOUNT_CLOSED`: an account was frozen, unfrozen or closed.\n"
        + "- `CARD_STATUS_CHANGED`: a card was activated, frozen, unfrozen, blocked or closed.\n"
        + "- `CARD_SPENDING_LIMITS_CHANGED`: a card's spending limits changed.\n"
        + "- `CARD_REPLACED`: a blocked or closed credit card was replaced by a new card on the same credit account.\n"
        + "- `CREDIT_ACCOUNT_CLOSED`: a Credit Account was paid off and closed.\n"
        + "- `CREDIT_LIMIT_CHANGED`: a customer lowered a Credit Account's Credit Limit.\n"
        + "- `LOAN_REPAYMENT_ACCOUNT_CHANGED`: a Loan's repayment account changed.\n"
        + "- `APPLICATION_SUBMITTED`, `APPLICATION_CANCELLED`: a customer applied for credit, or cancelled a pending Application.\n"
        + "- `APPLICATION_APPROVED`, `APPLICATION_DECLINED`: an Admin approved or declined an Application.\n"
        + "- `RECORD_VIEWED`, `RECORDS_SEARCHED`: an Admin looked at one record, or at a list or search of them.\n"
        + "- `DEAD_LETTERS_RETRIED`: an Admin sent the Dead Letters back to their consumers.")
public enum AuditEventType {
    SIGN_IN,
    SIGN_OUT,
    SIGN_IN_FAILED,
    LOGIN_LOCKOUT_STARTED,
    PASSWORD_CHANGED,
    PASSWORD_RESET,
    SESSION_REVOKED,
    ACCOUNT_FROZEN,
    ACCOUNT_UNFROZEN,
    ACCOUNT_CLOSED,
    CARD_STATUS_CHANGED,
    CARD_SPENDING_LIMITS_CHANGED,
    CARD_REPLACED,
    CREDIT_ACCOUNT_CLOSED,
    CREDIT_LIMIT_CHANGED,
    LOAN_REPAYMENT_ACCOUNT_CHANGED,
    APPLICATION_SUBMITTED,
    APPLICATION_CANCELLED,
    APPLICATION_APPROVED,
    APPLICATION_DECLINED,
    RECORD_VIEWED,
    RECORDS_SEARCHED,
    DEAD_LETTERS_RETRIED
}
