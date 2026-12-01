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
        'CREDIT_CARD_LATE_FEE'
        ) NOT NULL;

ALTER TABLE loan_installments
    ADD COLUMN late_fee_transaction_id BIGINT NULL AFTER interest_transaction_id,
    ADD COLUMN penalty_interest_transaction_id BIGINT NULL AFTER late_fee_transaction_id,
    ADD CONSTRAINT uk_loan_installments_late_fee_transaction UNIQUE (late_fee_transaction_id),
    ADD CONSTRAINT uk_loan_installments_penalty_interest_transaction UNIQUE (penalty_interest_transaction_id),
    ADD CONSTRAINT fk_loan_installments_late_fee_transaction
        FOREIGN KEY (late_fee_transaction_id) REFERENCES bank_transactions (id),
    ADD CONSTRAINT fk_loan_installments_penalty_interest_transaction
        FOREIGN KEY (penalty_interest_transaction_id) REFERENCES bank_transactions (id);

ALTER TABLE loans
    ADD COLUMN payoff_transaction_id BIGINT NULL AFTER disbursement_transaction_id,
    ADD CONSTRAINT uk_loans_payoff_transaction UNIQUE (payoff_transaction_id),
    ADD CONSTRAINT fk_loans_payoff_transaction
        FOREIGN KEY (payoff_transaction_id) REFERENCES bank_transactions (id);
