ALTER TABLE bank_transactions
    MODIFY COLUMN transaction_type ENUM (
        'DEPOSIT',
        'WITHDRAWAL',
        'TRANSFER',
        'LOAN_DISBURSEMENT',
        'LOAN_PAYMENT',
        'CARD_PURCHASE',
        'CARD_REFUND',
        'CREDIT_CARD_REPAYMENT',
        'CREDIT_CARD_INTEREST',
        'CREDIT_CARD_PAYOUT',
        'CREDIT_CARD_LATE_FEE'
        ) NOT NULL;

ALTER TABLE internal_accounts
    MODIFY COLUMN internal_account_purpose ENUM ('SETTLEMENT', 'INTEREST_INCOME', 'FEE_INCOME') NOT NULL;

INSERT INTO ledger_accounts
(
    created_at,
    updated_at,
    version,
    ledger_reference,
    type,
    currency,
    balance,
    status
)
VALUES
    (
        UTC_TIMESTAMP(6),
        UTC_TIMESTAMP(6),
        0,
        '00000000000000000000000000000009',
        'INCOME',
        'TRY',
        0.00,
        'ACTIVE'
    ),
    (
        UTC_TIMESTAMP(6),
        UTC_TIMESTAMP(6),
        0,
        '00000000000000000000000000000010',
        'INCOME',
        'USD',
        0.00,
        'ACTIVE'
    ),
    (
        UTC_TIMESTAMP(6),
        UTC_TIMESTAMP(6),
        0,
        '00000000000000000000000000000011',
        'INCOME',
        'EUR',
        0.00,
        'ACTIVE'
    ),
    (
        UTC_TIMESTAMP(6),
        UTC_TIMESTAMP(6),
        0,
        '00000000000000000000000000000012',
        'INCOME',
        'GBP',
        0.00,
        'ACTIVE'
    );

INSERT INTO internal_accounts
(
    created_at,
    updated_at,
    internal_account_purpose,
    currency_code,
    ledger_account_id
)
SELECT
    UTC_TIMESTAMP(6),
    UTC_TIMESTAMP(6),
    'FEE_INCOME',
    ledger_account.currency,
    ledger_account.id
FROM ledger_accounts ledger_account
WHERE ledger_account.ledger_reference IN
      (
       '00000000000000000000000000000009',
       '00000000000000000000000000000010',
       '00000000000000000000000000000011',
       '00000000000000000000000000000012'
          );

ALTER TABLE credit_statements
    ADD COLUMN late_fee_transaction_id BIGINT NULL AFTER interest_transaction_id,
    ADD CONSTRAINT uk_credit_statements_late_fee_transaction UNIQUE (late_fee_transaction_id),
    ADD CONSTRAINT fk_credit_statements_late_fee_transaction
        FOREIGN KEY (late_fee_transaction_id) REFERENCES bank_transactions (id);
