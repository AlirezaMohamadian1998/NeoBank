ALTER TABLE ledger_accounts
    MODIFY COLUMN status ENUM ('ACTIVE', 'FROZEN', 'CLOSED') NOT NULL;

ALTER TABLE accounts
    ADD COLUMN payout_account_id BIGINT NULL AFTER ledger_account_id,
    ADD CONSTRAINT fk_accounts_payout_account
        FOREIGN KEY (payout_account_id) REFERENCES accounts (id);

ALTER TABLE bank_transactions
    MODIFY COLUMN transaction_type ENUM (
        'DEPOSIT',
        'WITHDRAWAL',
        'TRANSFER',
        'LOAN_DISBURSEMENT',
        'LOAN_REPAYMENT',
        'LOAN_INTEREST',
        'LOAN_LATE_FEE',
        'LOAN_PENALTY_INTEREST',
        'LOAN_PAYOFF',
        'CARD_PURCHASE',
        'CARD_REFUND',
        'CREDIT_CARD_REPAYMENT',
        'CREDIT_CARD_INTEREST',
        'CREDIT_CARD_PAYOUT',
        'CREDIT_CARD_LATE_FEE',
        'SAVINGS_INTEREST',
        'ACCOUNT_CLOSING_PAYOUT'
        ) NOT NULL;
