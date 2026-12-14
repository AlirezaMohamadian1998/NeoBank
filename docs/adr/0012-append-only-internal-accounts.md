# Append-only Internal Accounts with a projected balance

Every deposit, withdrawal, outside-merchant card payment, interest or fee posting and cross-currency posting also
posts to one Internal Account per purpose and currency, such as TRY settlement. Updating that one row's balance in
every posting made parallel postings conflict on its version, use up their retries and fail with 503. Internal
Accounts are now append-only inside the posting: the entry is written with no balance after, the account row isn't
touched, and an `InternalEntryPosted` event goes into the transactional outbox in the same transaction. A Kafka
consumer applies each entry once to the account's Projected balance, which can lag behind its entries for a moment.
Customer accounts keep their balance and bounds checked inside the posting, since a customer's money must never go
below what is allowed. Internal Accounts have no balance bounds, because nothing could check one at posting time.

At this project's traffic a pessimistic lock on the internal row, or retrying with backoff, would also have worked.
We chose the projection because it removes the shared row from the posting path entirely rather than queueing
behind it, and because the outbox and Kafka also carry the customer notification emails. The cost is a broker to run,
a balance that is eventually consistent, and a nightly Reconciliation that checks each Projected balance against
its entries.

The publisher polls the outbox table. Debezium reading the PostgreSQL write-ahead log is the upgrade path once the
deployment has logical replication and an always-on host for it: the outbox columns already follow its Outbox Event
Router names, so the swap removes the poller without changing the events.
