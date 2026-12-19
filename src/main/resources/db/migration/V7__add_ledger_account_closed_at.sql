ALTER TABLE ledger_accounts
    ADD COLUMN closed_at TIMESTAMP(6) WITH TIME ZONE NULL;

UPDATE ledger_accounts
SET closed_at = updated_at
WHERE status = 'CLOSED';

ALTER TABLE ledger_accounts
    ADD CONSTRAINT chk_ledger_accounts_closed_at
        CHECK ((status = 'CLOSED') = (closed_at IS NOT NULL));
