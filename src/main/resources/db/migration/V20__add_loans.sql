ALTER TABLE bank_transactions
    MODIFY COLUMN transaction_type ENUM (
        'DEPOSIT',
        'WITHDRAWAL',
        'TRANSFER',
        'LOAN_DISBURSEMENT',
        'LOAN_REPAYMENT',
        'LOAN_INTEREST',
        'CARD_PURCHASE',
        'CARD_REFUND',
        'CREDIT_CARD_REPAYMENT',
        'CREDIT_CARD_INTEREST',
        'CREDIT_CARD_PAYOUT',
        'CREDIT_CARD_LATE_FEE'
        ) NOT NULL;

CREATE TABLE loans
(
    id                          BIGINT         NOT NULL AUTO_INCREMENT,
    created_at                  DATETIME(6)    NOT NULL,
    updated_at                  DATETIME(6)    NOT NULL,
    loan_reference              VARCHAR(32)    NOT NULL,
    customer_id                 BIGINT         NOT NULL,
    ledger_account_id           BIGINT         NOT NULL,
    disbursement_account_id     BIGINT         NOT NULL,
    repayment_account_id        BIGINT         NOT NULL,
    principal                   DECIMAL(19, 2) NOT NULL,
    annual_interest_rate        DECIMAL(6, 4)  NOT NULL,
    term_months                 INT            NOT NULL,
    disbursement_transaction_id BIGINT         NULL,

    CONSTRAINT pk_loans PRIMARY KEY (id),
    CONSTRAINT uk_loans_reference UNIQUE (loan_reference),
    CONSTRAINT uk_loans_ledger_account UNIQUE (ledger_account_id),
    CONSTRAINT uk_loans_disbursement_transaction UNIQUE (disbursement_transaction_id),
    CONSTRAINT chk_loans_reference_format
        CHECK (REGEXP_LIKE(loan_reference, '^[0-9a-f]{32}$', 'c')),
    CONSTRAINT chk_loans_principal_positive
        CHECK (principal > 0),
    CONSTRAINT chk_loans_annual_interest_rate_range
        CHECK (annual_interest_rate > 0 AND annual_interest_rate < 1),
    CONSTRAINT chk_loans_term_months_positive
        CHECK (term_months > 0),
    CONSTRAINT fk_loans_customer
        FOREIGN KEY (customer_id) REFERENCES customers (id),
    CONSTRAINT fk_loans_ledger_account
        FOREIGN KEY (ledger_account_id) REFERENCES ledger_accounts (id),
    CONSTRAINT fk_loans_disbursement_account
        FOREIGN KEY (disbursement_account_id) REFERENCES accounts (id),
    CONSTRAINT fk_loans_repayment_account
        FOREIGN KEY (repayment_account_id) REFERENCES accounts (id),
    CONSTRAINT fk_loans_disbursement_transaction
        FOREIGN KEY (disbursement_transaction_id) REFERENCES bank_transactions (id),

    INDEX idx_loans_customer_id (customer_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE loan_installments
(
    id                         BIGINT         NOT NULL AUTO_INCREMENT,
    created_at                 DATETIME(6)    NOT NULL,
    updated_at                 DATETIME(6)    NOT NULL,
    loan_id                    BIGINT         NOT NULL,
    installment_number         INT            NOT NULL,
    due_date                   DATE           NOT NULL,
    principal_amount           DECIMAL(19, 2) NOT NULL,
    interest_amount            DECIMAL(19, 2) NOT NULL,
    repayment_transaction_id   BIGINT         NULL,
    interest_transaction_id    BIGINT         NULL,

    CONSTRAINT pk_loan_installments PRIMARY KEY (id),
    CONSTRAINT uk_loan_installments_loan_number UNIQUE (loan_id, installment_number),
    CONSTRAINT uk_loan_installments_repayment_transaction UNIQUE (repayment_transaction_id),
    CONSTRAINT uk_loan_installments_interest_transaction UNIQUE (interest_transaction_id),
    CONSTRAINT chk_loan_installments_number_positive
        CHECK (installment_number > 0),
    CONSTRAINT chk_loan_installments_principal_non_negative
        CHECK (principal_amount >= 0),
    CONSTRAINT chk_loan_installments_interest_non_negative
        CHECK (interest_amount >= 0),
    CONSTRAINT chk_loan_installments_amount_positive
        CHECK (principal_amount + interest_amount > 0),
    CONSTRAINT fk_loan_installments_loan
        FOREIGN KEY (loan_id) REFERENCES loans (id),
    CONSTRAINT fk_loan_installments_repayment_transaction
        FOREIGN KEY (repayment_transaction_id) REFERENCES bank_transactions (id),
    CONSTRAINT fk_loan_installments_interest_transaction
        FOREIGN KEY (interest_transaction_id) REFERENCES bank_transactions (id),

    INDEX idx_loan_installments_due_date (due_date)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
