-- V2 gave each settlement account a made-up starting balance of 1,000,000,000.00 with no ledger entries behind it.
-- Reconciliation compares every balance with its entries, so it reported these four accounts every night, and a failed
-- job run now emails the Admins. Subtracted rather than set to 0, so that money that has really moved stays counted.
UPDATE ledger_accounts
SET balance = balance - 1000000000.00
WHERE ledger_reference IN (
    '00000000000000000000000000000001',
    '00000000000000000000000000000002',
    '00000000000000000000000000000003',
    '00000000000000000000000000000004'
);
