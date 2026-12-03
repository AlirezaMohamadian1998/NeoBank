ALTER TABLE ledger_accounts
    ADD COLUMN held_amount DECIMAL(19, 2) NOT NULL DEFAULT 0.00 AFTER balance,
    ADD CONSTRAINT chk_ledger_accounts_held_amount_non_negative
        CHECK (held_amount >= 0);

CREATE TABLE card_authorizations
(
    id                         BIGINT                                                   NOT NULL AUTO_INCREMENT,
    created_at                 DATETIME(6)                                              NOT NULL,
    updated_at                 DATETIME(6)                                              NOT NULL,
    reference                  VARCHAR(32)                                              NOT NULL,
    card_id                    BIGINT                                                   NOT NULL,
    merchant_ledger_account_id BIGINT                                                   NOT NULL,
    merchant_name              VARCHAR(128)                                             NOT NULL,
    note                       VARCHAR(255)                                             NULL,
    amount                     DECIMAL(19, 2)                                           NOT NULL,
    currency                   ENUM ('USD', 'EUR', 'GBP', 'TRY')                        NOT NULL,
    fx_info_id                 BIGINT                                                   NULL,
    status                     ENUM ('AUTHORIZED', 'CAPTURED', 'RELEASED', 'EXPIRED') NOT NULL,
    expires_at                 DATETIME(6)                                              NOT NULL,
    purchase_transaction_id    BIGINT                                                   NULL,

    CONSTRAINT pk_card_authorizations PRIMARY KEY (id),
    CONSTRAINT uk_card_authorizations_reference UNIQUE (reference),
    CONSTRAINT uk_card_authorizations_fx_info UNIQUE (fx_info_id),
    CONSTRAINT uk_card_authorizations_purchase_transaction UNIQUE (purchase_transaction_id),
    CONSTRAINT chk_card_authorizations_reference_format
        CHECK (REGEXP_LIKE(reference, '^[0-9a-f]{32}$', 'c')),
    CONSTRAINT chk_card_authorizations_merchant_name_not_blank
        CHECK (CHAR_LENGTH(TRIM(merchant_name)) > 0),
    CONSTRAINT chk_card_authorizations_note_not_blank
        CHECK (note IS NULL OR CHAR_LENGTH(TRIM(note)) > 0),
    CONSTRAINT chk_card_authorizations_amount_positive
        CHECK (amount > 0),
    CONSTRAINT chk_card_authorizations_purchase_iff_captured
        CHECK ((status = 'CAPTURED') = (purchase_transaction_id IS NOT NULL)),
    CONSTRAINT fk_card_authorizations_card
        FOREIGN KEY (card_id) REFERENCES cards (id),
    CONSTRAINT fk_card_authorizations_merchant_ledger_account
        FOREIGN KEY (merchant_ledger_account_id) REFERENCES ledger_accounts (id),
    CONSTRAINT fk_card_authorizations_fx_info
        FOREIGN KEY (fx_info_id) REFERENCES fx_info (id),
    CONSTRAINT fk_card_authorizations_purchase_transaction
        FOREIGN KEY (purchase_transaction_id) REFERENCES bank_transactions (id),

    INDEX idx_card_authorizations_status_expires_at (status, expires_at),
    INDEX idx_card_authorizations_card_created_at (card_id, created_at),
    INDEX idx_card_authorizations_merchant_created_at (merchant_ledger_account_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
