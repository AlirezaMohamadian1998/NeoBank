ALTER TABLE ledger_accounts
    MODIFY COLUMN type ENUM ('ASSET', 'LIABILITY', 'INCOME', 'EXPENSE') NOT NULL;

ALTER TABLE internal_accounts
    MODIFY COLUMN internal_account_purpose ENUM ('SETTLEMENT', 'INTEREST_INCOME', 'FEE_INCOME', 'INTEREST_EXPENSE') NOT NULL;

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
        'SAVINGS_INTEREST'
        ) NOT NULL;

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
    (UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0, '00000000000000000000000000000013', 'EXPENSE', 'TRY', 0.00, 'ACTIVE'),
    (UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0, '00000000000000000000000000000014', 'EXPENSE', 'USD', 0.00, 'ACTIVE'),
    (UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0, '00000000000000000000000000000015', 'EXPENSE', 'EUR', 0.00, 'ACTIVE'),
    (UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0, '00000000000000000000000000000016', 'EXPENSE', 'GBP', 0.00, 'ACTIVE');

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
    'INTEREST_EXPENSE',
    ledger_account.currency,
    ledger_account.id
FROM ledger_accounts ledger_account
WHERE ledger_account.ledger_reference IN
      (
       '00000000000000000000000000000013',
       '00000000000000000000000000000014',
       '00000000000000000000000000000015',
       '00000000000000000000000000000016'
          );

CREATE TABLE savings_interest_rate_schedules
(
    id              BIGINT                            NOT NULL AUTO_INCREMENT,
    created_at      DATETIME(6)                       NOT NULL,
    updated_at      DATETIME(6)                       NOT NULL,
    currency        ENUM ('USD', 'EUR', 'GBP', 'TRY') NOT NULL,
    effective_date  DATE                              NOT NULL,
    minimum_balance DECIMAL(19, 2)                    NOT NULL,

    CONSTRAINT pk_savings_interest_rate_schedules PRIMARY KEY (id),
    CONSTRAINT uk_savings_interest_rate_schedules_currency_effective_date UNIQUE (currency, effective_date),
    CONSTRAINT chk_savings_interest_rate_schedules_minimum_balance_positive
        CHECK (minimum_balance > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE savings_interest_tiers
(
    schedule_id BIGINT         NOT NULL,
    lower_limit DECIMAL(19, 2) NOT NULL,
    annual_rate DECIMAL(6, 4)  NOT NULL,

    CONSTRAINT pk_savings_interest_tiers PRIMARY KEY (schedule_id, lower_limit),
    CONSTRAINT chk_savings_interest_tiers_lower_limit_non_negative
        CHECK (lower_limit >= 0),
    CONSTRAINT chk_savings_interest_tiers_annual_rate_range
        CHECK (annual_rate >= 0 AND annual_rate < 1),
    CONSTRAINT fk_savings_interest_tiers_schedule
        FOREIGN KEY (schedule_id) REFERENCES savings_interest_rate_schedules (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE savings_interest_periods
(
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    created_at     DATETIME(6) NOT NULL,
    updated_at     DATETIME(6) NOT NULL,
    account_id     BIGINT      NOT NULL,
    period_start   DATE        NOT NULL,
    period_end     DATE        NOT NULL,
    transaction_id BIGINT      NULL,

    CONSTRAINT pk_savings_interest_periods PRIMARY KEY (id),
    CONSTRAINT uk_savings_interest_periods_account_period_start UNIQUE (account_id, period_start),
    CONSTRAINT uk_savings_interest_periods_transaction UNIQUE (transaction_id),
    CONSTRAINT chk_savings_interest_periods_period_order
        CHECK (period_start < period_end),
    CONSTRAINT fk_savings_interest_periods_account
        FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT fk_savings_interest_periods_transaction
        FOREIGN KEY (transaction_id) REFERENCES bank_transactions (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE savings_interest_period_lines
(
    period_id   BIGINT         NOT NULL,
    schedule_id BIGINT         NOT NULL,
    lower_limit DECIMAL(19, 2) NOT NULL,
    start_date  DATE           NOT NULL,
    end_date    DATE           NOT NULL,
    amount      DECIMAL(19, 2) NOT NULL,

    CONSTRAINT pk_savings_interest_period_lines PRIMARY KEY (period_id, schedule_id, lower_limit),
    CONSTRAINT chk_savings_interest_period_lines_date_order
        CHECK (start_date < end_date),
    CONSTRAINT chk_savings_interest_period_lines_amount_non_negative
        CHECK (amount >= 0),
    CONSTRAINT fk_savings_interest_period_lines_period
        FOREIGN KEY (period_id) REFERENCES savings_interest_periods (id),
    CONSTRAINT fk_savings_interest_period_lines_tier
        FOREIGN KEY (schedule_id, lower_limit) REFERENCES savings_interest_tiers (schedule_id, lower_limit)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

INSERT INTO savings_interest_rate_schedules (created_at, updated_at, currency, effective_date, minimum_balance)
VALUES
    (UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 'TRY', '2026-12-04', 2500.00),
    (UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 'USD', '2026-12-04', 250.00),
    (UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 'EUR', '2026-12-04', 250.00),
    (UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 'GBP', '2026-12-04', 250.00);

INSERT INTO savings_interest_tiers (schedule_id, lower_limit, annual_rate)
SELECT schedule.id, tier.lower_limit, tier.annual_rate
FROM savings_interest_rate_schedules schedule
         JOIN (
    SELECT 'TRY' AS currency, 0.00 AS lower_limit, 0.3500 AS annual_rate
    UNION ALL SELECT 'TRY', 50000.00, 0.4000
    UNION ALL SELECT 'TRY', 250000.00, 0.4500
    UNION ALL SELECT 'USD', 0.00, 0.0050
    UNION ALL SELECT 'USD', 10000.00, 0.0150
    UNION ALL SELECT 'EUR', 0.00, 0.0050
    UNION ALL SELECT 'EUR', 10000.00, 0.0150
    UNION ALL SELECT 'GBP', 0.00, 0.0050
    UNION ALL SELECT 'GBP', 10000.00, 0.0150
) tier ON tier.currency = schedule.currency
WHERE schedule.effective_date = '2026-12-04';
