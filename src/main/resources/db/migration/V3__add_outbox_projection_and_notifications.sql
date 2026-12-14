-- Column names follow Debezium's Outbox Event Router (id, aggregatetype, aggregateid, type, payload),
-- so the polling publisher can be swapped for CDC without changing the services that record events.
CREATE TABLE outbox_events
(
    id            UUID                        NOT NULL,
    position      BIGINT                      NOT NULL GENERATED ALWAYS AS IDENTITY,
    aggregatetype VARCHAR(64)                 NOT NULL,
    aggregateid   VARCHAR(64)                 NOT NULL,
    type          VARCHAR(64)                 NOT NULL,
    event_version INT                         NOT NULL,
    payload       JSONB                       NOT NULL,
    created_at    TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    published_at  TIMESTAMP(6) WITH TIME ZONE NULL,

    CONSTRAINT pk_outbox_events PRIMARY KEY (id),
    CONSTRAINT uk_outbox_events_position UNIQUE (position),
    CONSTRAINT chk_outbox_events_event_version_positive
        CHECK (event_version > 0)
);

CREATE INDEX idx_outbox_events_unpublished ON outbox_events (position) WHERE published_at IS NULL;
CREATE INDEX idx_outbox_events_published_at ON outbox_events (published_at) WHERE published_at IS NOT NULL;

-- The projection's inbox: one row per internal entry already applied to its Internal Account's balance.
-- Kept forever, because Reconciliation compares each Projected balance with the entries listed here.
CREATE TABLE projected_internal_entries
(
    ledger_entry_id BIGINT                      NOT NULL,
    projected_at    TIMESTAMP(6) WITH TIME ZONE NOT NULL,

    CONSTRAINT pk_projected_internal_entries PRIMARY KEY (ledger_entry_id),
    CONSTRAINT fk_projected_internal_entries_ledger_entry
        FOREIGN KEY (ledger_entry_id) REFERENCES ledger_entries (id)
);

-- The notification consumer's inbox: events already handled, kept as long as Kafka keeps them.
CREATE TABLE processed_notification_events
(
    event_id     UUID                        NOT NULL,
    processed_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,

    CONSTRAINT pk_processed_notification_events PRIMARY KEY (event_id)
);

CREATE INDEX idx_processed_notification_events_processed_at ON processed_notification_events (processed_at);

-- Internal entries are appended without touching their account's balance, so they have no balance after.
ALTER TABLE ledger_entries ALTER COLUMN balance_after DROP NOT NULL;

-- An Internal Account's balance is projected after the posting commits, so no bound could be enforced on it.
UPDATE ledger_accounts
SET min_balance = NULL,
    max_balance = NULL
WHERE id IN (SELECT ledger_account_id FROM internal_accounts);

ALTER TABLE loan_installments ADD COLUMN failed_collection_at DATE NULL;

-- Starts at 0 for everyone; the move from the Redis-only version ends all sessions once on deploy.
ALTER TABLE customers ADD COLUMN password_version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE customers ADD CONSTRAINT chk_customers_password_version_non_negative CHECK (password_version >= 0);
