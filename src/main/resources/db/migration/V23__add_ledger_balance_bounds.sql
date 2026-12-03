ALTER TABLE ledger_accounts
    ADD COLUMN min_balance DECIMAL(19, 2) NULL AFTER balance,
    ADD COLUMN max_balance DECIMAL(19, 2) NULL AFTER min_balance;

UPDATE ledger_accounts
SET min_balance = 0.00
WHERE NOT negative_balance_allowed;

UPDATE ledger_accounts la
    JOIN credit_accounts ca ON ca.ledger_account_id = la.id
SET la.max_balance = ca.credit_limit;

ALTER TABLE ledger_accounts
    DROP CHECK chk_ledger_accounts_balance_non_negative,
    DROP COLUMN negative_balance_allowed,
    ADD CONSTRAINT chk_ledger_accounts_balance_not_below_min
        CHECK (min_balance IS NULL OR balance >= min_balance),
    ADD CONSTRAINT chk_ledger_accounts_max_balance_positive
        CHECK (max_balance IS NULL OR max_balance > 0),
    ADD CONSTRAINT chk_ledger_accounts_min_balance_not_positive
        CHECK (min_balance IS NULL OR min_balance <= 0);

ALTER TABLE credit_accounts
    DROP CHECK chk_credit_accounts_credit_limit_positive,
    DROP COLUMN credit_limit;
