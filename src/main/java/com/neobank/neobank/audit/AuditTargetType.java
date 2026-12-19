package com.neobank.neobank.audit;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = "The kind of record an event acted on:\n"
        + "- `SESSION`: a session; the reference is the session's id from the sessions list.\n"
        + "- `CUSTOMER`: a customer; the reference is the customer's reference.\n"
        + "- `ACCOUNT`: an account; the reference is its 14-digit number.\n"
        + "- `CREDIT_ACCOUNT`: a Credit Account; the reference is its 14-digit number.\n"
        + "- `DEBIT_CARD`, `CREDIT_CARD`: a card; the reference is the card's reference.\n"
        + "- `LOAN`: a Loan; the reference is the Loan's reference.\n"
        + "- `CREDIT_STATEMENT`: a credit card statement; the reference is the statement's reference.\n"
        + "- `LOAN_INSTALLMENT`: a Loan's Installments, listed by an Admin, without a reference.\n"
        + "- `TRANSACTION`: a transaction; the reference is the transaction's reference.\n"
        + "- `INTERNAL_ACCOUNT`: the bank's own accounts, or one account's postings, read by an Admin, without a reference.\n"
        + "- `MONEY_SUMMARY`: the bank's money summary, read by an Admin, without a reference.\n"
        + "- `AUDIT_EVENT`: the Audit Log, searched by an Admin, without a reference.\n"
        + "- `APPLICATION`: an Application for credit; the reference is the Application's reference.\n"
        + "- `CREDIT_HISTORY`: a customer's Credit History, read by an Admin; the reference is the customer's reference.\n"
        + "- `CASH_FLOW`: a customer's monthly money in and out, read by an Admin; the reference is the customer's reference.")
public enum AuditTargetType {
    SESSION,
    CUSTOMER,
    ACCOUNT,
    CREDIT_ACCOUNT,
    DEBIT_CARD,
    CREDIT_CARD,
    CREDIT_STATEMENT,
    LOAN,
    LOAN_INSTALLMENT,
    TRANSACTION,
    INTERNAL_ACCOUNT,
    MONEY_SUMMARY,
    AUDIT_EVENT,
    APPLICATION,
    CREDIT_HISTORY,
    CASH_FLOW
}
