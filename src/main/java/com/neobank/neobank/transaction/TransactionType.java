package com.neobank.neobank.transaction;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(enumAsRef = true, description = "What kind of transaction it is:\n- `DEPOSIT`: money paid into a Deposit Account.\n- `WITHDRAWAL`: money taken out of a Deposit Account.\n- `TRANSFER`: money moved between two Deposit Accounts.\n- `LOAN_DISBURSEMENT`: a Loan paid into its Current Account.\n- `LOAN_REPAYMENT`: an Installment paid, by Collection or Repayment.\n- `LOAN_INTEREST`, `LOAN_LATE_FEE`, `LOAN_PENALTY_INTEREST`: a Loan charge booked inside the bank; the customer pays it within a Repayment, Collection or Payoff, so it is never on their accounts.\n- `LOAN_PAYOFF`: a Loan paid off at once.\n- `CARD_PURCHASE`: a captured card payment: a Purchase for the cardholder, a Card Sale for the merchant.\n- `CARD_REFUND`: a Purchase refunded: a card refund for the cardholder, a Sale Refund for the merchant.\n- `CREDIT_CARD_REPAYMENT`: a Repayment into a credit card.\n- `CREDIT_CARD_INTEREST`: interest charged by a credit card statement.\n- `CREDIT_CARD_PAYOUT`: a credit card's credit balance paid out.\n- `CREDIT_CARD_LATE_FEE`: a Late Fee for a missed minimum payment.\n- `SAVINGS_INTEREST`: an Interest Payment into a Savings Account.\n- `ACCOUNT_CLOSING_PAYOUT`: a closing Deposit Account's balance paid to another of the customer's accounts.")
public enum TransactionType {
    DEPOSIT,
    WITHDRAWAL,
    TRANSFER,
    LOAN_DISBURSEMENT,
    LOAN_REPAYMENT,
    LOAN_INTEREST,
    LOAN_LATE_FEE,
    LOAN_PENALTY_INTEREST,
    LOAN_PAYOFF,
    CARD_PURCHASE,
    CARD_REFUND,
    CREDIT_CARD_REPAYMENT,
    CREDIT_CARD_INTEREST,
    CREDIT_CARD_PAYOUT,
    CREDIT_CARD_LATE_FEE,
    SAVINGS_INTEREST,
    ACCOUNT_CLOSING_PAYOUT
}
