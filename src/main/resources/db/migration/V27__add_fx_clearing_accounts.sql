ALTER TABLE internal_accounts
    MODIFY COLUMN internal_account_purpose ENUM ('SETTLEMENT', 'INTEREST_INCOME', 'FEE_INCOME', 'INTEREST_EXPENSE', 'FX_CLEARING') NOT NULL;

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
    (UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0, '00000000000000000000000000000017', 'LIABILITY', 'TRY', 0.00, 'ACTIVE'),
    (UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0, '00000000000000000000000000000018', 'LIABILITY', 'USD', 0.00, 'ACTIVE'),
    (UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0, '00000000000000000000000000000019', 'LIABILITY', 'EUR', 0.00, 'ACTIVE'),
    (UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0, '00000000000000000000000000000020', 'LIABILITY', 'GBP', 0.00, 'ACTIVE');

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
    'FX_CLEARING',
    ledger_account.currency,
    ledger_account.id
FROM ledger_accounts ledger_account
WHERE ledger_account.ledger_reference IN
      (
       '00000000000000000000000000000017',
       '00000000000000000000000000000018',
       '00000000000000000000000000000019',
       '00000000000000000000000000000020'
          );
